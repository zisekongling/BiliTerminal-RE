# -*- coding: utf-8 -*-
"""APK 增量补丁生成器（CI 用）。

一次调用可处理多组「旧包 → 新包」，每对产出一个补丁文件，最后写一份 patch-index.json。
生成后会**立刻用补丁把旧包重建一遍**，整包 sha256 与新包不一致就报错退出——
宁可让发版红掉，也不要往 Release 上传一个还原不出来的补丁。

补丁格式（APKDP1，全部小端）见 docs/agents/delta-patch.md；
应用侧（Java / 设备端）只依赖 java.util.zip，POC 已在 Android 4.4 / 5.0 / 17 上验证过。

用法：
  python3 make_delta_patch.py --out-dir <目录> \
      --pair <旧包> <新包> <补丁名> [--pair ...]
"""
import argparse
import hashlib
import json
import os
import struct
import sys
import zlib

MAGIC = b"APKDP1"
FORMAT_VERSION = 1


def die(msg):
    print("::error::" + msg, file=sys.stderr)
    sys.exit(1)


def read_at(f, off, n):
    f.seek(off)
    return f.read(n)


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as g:
        for chunk in iter(lambda: g.read(1 << 20), b""):
            h.update(chunk)
    return h.digest()


def parse_apk(path):
    """返回 (fileSize, entries, tailStart)。entries 按 local header 偏移升序。

    只支持非 zip64 的普通 APK（AGP 产物满足）；遇到 zip64 直接报错而不是猜。
    """
    with open(path, "rb") as f:
        size = f.seek(0, 2)
        back = min(size, 65535 + 22)
        f.seek(size - back)
        buf = f.read(back)
        idx = buf.rfind(b"PK\x05\x06")
        if idx < 0:
            die("找不到 EOCD（不是 zip）：" + path)
        _sig, _d, _cd, _nd, n_total, cd_size, cd_off, _c = struct.unpack("<IHHHHIIH", buf[idx:idx + 22])
        if n_total == 0xFFFF or cd_off == 0xFFFFFFFF or cd_size == 0xFFFFFFFF:
            die("不支持 zip64：" + path)
        f.seek(cd_off)
        cd = f.read(cd_size)
        p = 0
        entries = []
        for _ in range(n_total):
            if cd[p:p + 4] != b"PK\x01\x02":
                die("中央目录签名不对（偏移 %d）：%s" % (p, path))
            (sig, _vm, _vn, flag, method, _t, _dt, crc, comp_len, uncomp_len,
             fn_len, ex_len, cm_len, _ds, _ia, _ea, lho) = struct.unpack("<IHHHHHHIIIHHHHHII", cd[p:p + 46])
            name = cd[p + 46:p + 46 + fn_len]
            p += 46 + fn_len + ex_len + cm_len
            entries.append(dict(name=name, flag=flag, method=method, compLen=comp_len,
                                uncompLen=uncomp_len, crc=crc, headerOffset=lho))
        entries.sort(key=lambda e: e["headerOffset"])

        for e in entries:
            hdr = read_at(f, e["headerOffset"], 30)
            if hdr[:4] != b"PK\x03\x04":
                die("local header 签名不对：%s（%s）" % (path, e["name"].decode("utf-8", "replace")))
            (_s, _vn, fl, _m, _t, _d, _c, cs, _us, fnl, exl) = struct.unpack("<IHHHHHIIIHH", hdr)
            e["headerLen"] = 30 + fnl + exl
            e["headerRaw"] = read_at(f, e["headerOffset"], e["headerLen"])
            e["dataOffset"] = e["headerOffset"] + e["headerLen"]
            if fl & 8 and cs:
                # 数据描述符：尺寸以中央目录为准
                e["compLen"] = cs
            e["dataEnd"] = e["dataOffset"] + e["compLen"]
            e["key"] = e["name"]

    tail_start = entries[-1]["dataEnd"] if entries else 0
    return size, entries, tail_start


def inflate_entry(f, e):
    if e["method"] == 0:
        return read_at(f, e["dataOffset"], e["compLen"])
    d = zlib.decompressobj(-15)
    data = read_at(f, e["dataOffset"], e["compLen"])
    return d.decompress(data) + d.flush()


def raw_deflate(data, level=9):
    c = zlib.compressobj(level, zlib.DEFLATED, -15)
    return c.compress(data) + c.flush()


HASH_BLOCK = 8


def build_delta(old, new):
    """8 字节块索引 + 贪婪向前扩展。返回 [('copy', off, len) | ('lit', bytes)]。"""
    ops = []
    idx = {}
    n_old = len(old)
    if n_old >= HASH_BLOCK:
        for i in range(0, n_old - HASH_BLOCK + 1):
            k = old[i:i + HASH_BLOCK]
            bucket = idx.get(k)
            if bucket is None:
                idx[k] = [i]
            elif len(bucket) < 4:
                bucket.append(i)
    n = len(new)
    lit_start = 0
    i = 0
    while i < n:
        best_len = 0
        best_off = 0
        if i + HASH_BLOCK <= n:
            cands = idx.get(new[i:i + HASH_BLOCK])
            if cands:
                for c in cands:
                    ln = HASH_BLOCK
                    max_fwd = min(n - i, n_old - c)
                    while ln < max_fwd and new[i + ln] == old[c + ln]:
                        ln += 1
                    if ln > best_len:
                        best_len = ln
                        best_off = c
                        if ln == max_fwd:
                            break
        if best_len >= HASH_BLOCK:
            if i > lit_start:
                ops.append(("lit", new[lit_start:i]))
            ops.append(("copy", best_off, best_len))
            i += best_len
            lit_start = i
        else:
            i += 1
    if lit_start < n:
        ops.append(("lit", new[lit_start:n]))
    return ops


def probe_level(f, e, content):
    """找出能逐字节重现原压缩流的 zlib level（1..9）。"""
    orig = read_at(f, e["dataOffset"], e["compLen"])
    for lv in range(1, 10):
        if raw_deflate(content, lv) == orig:
            return lv, True
    return 9, False


def pack_ops(ops):
    out = bytearray()
    for op in ops:
        if op[0] == "copy":
            out += b"\x00" + struct.pack("<QI", op[1], op[2])
        else:
            b = op[1]
            out += b"\x01" + struct.pack("<I", len(b)) + b
    return bytes(out)


def generate(old_path, new_path, out_path):
    old_size, old_entries, old_tail_start = parse_apk(old_path)
    new_size, new_entries, new_tail_start = parse_apk(new_path)
    old_by_key = {e["key"]: e for e in old_entries}

    with open(old_path, "rb") as of, open(new_path, "rb") as nf:
        segs = []
        pos = 0
        stats = dict(copyBytes=0, copyCount=0, rebuild=0, rebuildOld=0, rawBytes=0,
                     opsRaw=0, opsDef=0, litBytes=0, levelHit=0, levelMiss=0)
        for e in new_entries:
            if e["headerOffset"] != pos:
                gap = read_at(nf, pos, e["headerOffset"] - pos)
                segs.append(("raw", gap))
                stats["rawBytes"] += len(gap)
                pos = e["headerOffset"]
            oe = old_by_key.get(e["key"])
            same = False
            if oe is not None and oe["headerLen"] == e["headerLen"] and oe["compLen"] == e["compLen"]:
                if (read_at(of, oe["headerOffset"], oe["headerLen"] + oe["compLen"])
                        == read_at(nf, e["headerOffset"], e["headerLen"] + e["compLen"])):
                    same = True
            if same:
                segs.append(("copy", oe["headerOffset"], e["headerLen"] + e["compLen"]))
                stats["copyBytes"] += e["headerLen"] + e["compLen"]
                stats["copyCount"] += 1
            else:
                new_content = inflate_entry(nf, e)
                if len(new_content) != e["uncompLen"]:
                    die("解压长度与中央目录不符：%s（%d != %d）"
                        % (e["name"].decode("utf-8", "replace"), len(new_content), e["uncompLen"]))
                if oe is not None:
                    ops = build_delta(inflate_entry(of, oe), new_content)
                else:
                    ops = [("lit", new_content)]
                ops_raw = pack_ops(ops)
                ops_def = raw_deflate(ops_raw)
                stats["opsRaw"] += len(ops_raw)
                stats["opsDef"] += len(ops_def)
                for o in ops:
                    if o[0] == "lit":
                        stats["litBytes"] += len(o[1])
                if e["method"] == 0:
                    level, ok = 0, True
                else:
                    level, ok = probe_level(nf, e, new_content)
                stats["levelHit" if ok else "levelMiss"] += 1
                segs.append(("rebuild", e, oe, ops_def, len(ops_raw), level))
                stats["rebuild"] += 1
                if oe is not None:
                    stats["rebuildOld"] += 1
            pos = e["dataEnd"]
        if pos != new_tail_start:
            die("内容段没有结束在签名块起点（%d != %d）：%s" % (pos, new_tail_start, new_path))
        tail = read_at(nf, new_tail_start, new_size - new_tail_start)

    tail_def = raw_deflate(tail)
    old_sha = sha256_of(old_path)
    new_sha = sha256_of(new_path)

    out = bytearray()
    out += MAGIC + struct.pack("<I", FORMAT_VERSION)
    out += struct.pack("<Q", old_size) + old_sha
    out += struct.pack("<Q", new_size) + new_sha
    out += struct.pack("<I", len(segs))
    for s in segs:
        if s[0] == "copy":
            out += b"\x00" + struct.pack("<QQ", s[1], s[2])
        elif s[0] == "raw":
            d = raw_deflate(s[1])
            out += b"\x02" + struct.pack("<III", len(s[1]), len(d), 0) + d
        else:
            e, oe, ops_def, ops_raw_len, level = s[1], s[2], s[3], s[4], s[5]
            out += b"\x01"
            out += struct.pack("<H", e["headerLen"]) + e["headerRaw"]
            out += struct.pack("<BB", e["method"], level)
            if oe is not None:
                out += b"\x01" + struct.pack("<BQQQ", oe["method"], oe["dataOffset"],
                                             oe["compLen"], oe["uncompLen"])
            else:
                out += b"\x00"
            out += struct.pack("<QII", e["uncompLen"], ops_raw_len, len(ops_def)) + ops_def
    out += struct.pack("<II", len(tail), len(tail_def)) + tail_def

    with open(out_path, "wb") as g:
        g.write(bytes(out))

    stats.update(patchBytes=len(out), oldBytes=old_size, newBytes=new_size,
                 oldSha=old_sha.hex(), newSha=new_sha.hex())
    return stats


class Reader(object):
    def __init__(self, path):
        self.f = open(path, "rb")
        self.size = self.f.seek(0, 2)
        self.pos = 0

    def take(self, n):
        self.f.seek(self.pos)
        b = self.f.read(n)
        if len(b) != n:
            die("补丁被截断：偏移 %d 处要 %d 字节，只读到 %d" % (self.pos, n, len(b)))
        self.pos += n
        return b

    def u8(self):
        return struct.unpack("<B", self.take(1))[0]

    def u16(self):
        return struct.unpack("<H", self.take(2))[0]

    def u32(self):
        return struct.unpack("<I", self.take(4))[0]

    def u64(self):
        return struct.unpack("<Q", self.take(8))[0]


def apply_patch(old_path, patch_path, out_path):
    """按补丁把旧包重建出来。只用于生成端自检，逐字节对齐应用侧语义。"""
    r = Reader(patch_path)
    if r.take(len(MAGIC)) != MAGIC:
        die("不是 APKDP1 补丁：" + patch_path)
    ver = r.u32()
    if ver != FORMAT_VERSION:
        die("补丁版本不支持：%d" % ver)
    old_size = r.u64()
    old_sha = r.take(32)
    new_size = r.u64()
    new_sha = r.take(32)
    seg_count = r.u32()

    with open(old_path, "rb") as of, open(out_path, "wb") as nf:
        if os.path.getsize(old_path) != old_size:
            die("旧包大小与补丁不符（%d != %d）：%s" % (os.path.getsize(old_path), old_size, old_path))
        if sha256_of(old_path) != old_sha:
            die("旧包 sha256 与补丁不符：" + old_path)
        for _ in range(seg_count):
            kind = r.u8()
            if kind == 0:
                off, ln = r.u64(), r.u64()
                nf.write(read_at(of, off, ln))
            elif kind == 2:
                raw_len, def_len = r.u32(), r.u32()
                blob = r.take(def_len)
                nf.write(zlib.decompressobj(-15).decompress(blob))
            elif kind == 1:
                hdr_len = r.u16()
                header = r.take(hdr_len)
                method, level = r.u8(), r.u8()
                has_old = r.u8()
                old_content = b""
                if has_old:
                    oe = dict(method=r.u8(), dataOffset=r.u64(), compLen=r.u64(), uncompLen=r.u64())
                    old_content = inflate_entry(of, oe)
                uncomp_len, ops_raw_len, ops_def_len = r.u64(), r.u32(), r.u32()
                ops = zlib.decompressobj(-15).decompress(r.take(ops_def_len))
                content = bytearray()
                p = 0
                while p < len(ops):
                    op = ops[p]
                    if op == 0:
                        off, ln = struct.unpack("<QI", ops[p + 1:p + 13])
                        content += old_content[off:off + ln]
                        p += 13
                    else:
                        ln = struct.unpack("<I", ops[p + 1:p + 5])[0]
                        content += ops[p + 5:p + 5 + ln]
                        p += 5 + ln
                if len(content) != uncomp_len:
                    die("重组长度不符（%d != %d）" % (len(content), uncomp_len))
                nf.write(header)
                nf.write(content if method == 0 else raw_deflate(bytes(content), level))
            else:
                die("未知段类型：%d" % kind)
        tail_len, tail_def_len = r.u32(), r.u32()
        nf.write(zlib.decompressobj(-15).decompress(r.take(tail_def_len)))

    got = sha256_of(out_path)
    if got != new_sha:
        die("自检失败：用补丁重建的包 sha256 与新包不一致（%s）" % out_path)
    return new_sha.hex()


def main():
    ap = argparse.ArgumentParser(description="生成 APK 增量补丁并自检")
    ap.add_argument("--out-dir", required=True)
    ap.add_argument("--pair", nargs=3, action="append", required=True,
                    metavar=("旧包", "新包", "补丁名"))
    ap.add_argument("--index", default=None, help="patch-index.json 输出路径，默认写在 out-dir 下")
    ap.add_argument("--skip-verify", action="store_true", help="跳过自检（只在排查时用）")
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)
    records = []
    for old_path, new_path, name in args.pair:
        for p in (old_path, new_path):
            if not os.path.isfile(p):
                die("找不到包：" + p)
        out_path = os.path.join(args.out_dir, name)
        print("== %s  (%s → %s)" % (name, os.path.basename(old_path), os.path.basename(new_path)))
        st = generate(old_path, new_path, out_path)
        if not args.skip_verify:
            apply_patch(old_path, out_path, out_path + ".verify")
            os.remove(out_path + ".verify")
        pct = 100.0 * st["patchBytes"] / st["newBytes"]
        print("   补丁 %d 字节 = 新包的 %.2f%%；原样搬 %d 段 / %d 字节；重组 %d 条（旧包有同名 %d）；"
              "level 命中 %d / 未命中 %d；自检 %s"
              % (st["patchBytes"], pct, st["copyCount"], st["copyBytes"], st["rebuild"],
                 st["rebuildOld"], st["levelHit"], st["levelMiss"],
                 "跳过" if args.skip_verify else "通过"))
        records.append(dict(
            file=name,
            oldFile=os.path.basename(old_path),
            newFile=os.path.basename(new_path),
            patchBytes=st["patchBytes"],
            newBytes=st["newBytes"],
            ratio=round(pct / 100.0, 4),
            oldSha256=st["oldSha"],
            newSha256=st["newSha"],
        ))

    index_path = args.index or os.path.join(args.out_dir, "patch-index.json")
    with open(index_path, "w", encoding="utf-8") as g:
        json.dump(dict(format="APKDP1", version=FORMAT_VERSION, patches=records),
                  g, ensure_ascii=False, indent=2)
        g.write("\n")
    total = sum(r["patchBytes"] for r in records)
    print("共 %d 个补丁 / %d 字节；索引 %s" % (len(records), total, index_path))


if __name__ == "__main__":
    main()
