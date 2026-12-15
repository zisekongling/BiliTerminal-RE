"""阻止布局新增字号硬编码；只检查 XML，不假装覆盖程序设置的字号。"""
import argparse
from collections import Counter
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

NAMESPACES = {'http://schemas.android.com/apk/res/android', 'http://schemas.android.com/apk/res-auto'}
ATTRIBUTES = {'textSize', 'autoSizeMinTextSize', 'autoSizeMaxTextSize', 'autoSizeStepGranularity'}
LITERAL = re.compile(r'[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:sp|dp|dip|px|pt|in|mm)')
LAYOUT = re.compile(r'app/src/[^/]+/res/layout(?:-[^/]+)?/[^/]+\.xml')


def scan(path, data):
    counts = Counter()
    for elem in ET.fromstring(data).iter():
        view_id = elem.get('{http://schemas.android.com/apk/res/android}id', '').rsplit('/', 1)[-1]
        for key, value in elem.attrib.items():
            ns, sep, name = key[1:].partition('}') if key.startswith('{') else ('', '', key)
            if sep and ns in NAMESPACES and name in ATTRIBUTES and LITERAL.fullmatch(value.strip()):
                counts[path, elem.tag, view_id, ns, name, value.strip()] += 1
    return counts


def inventory(baseline=None):
    def git(*args):
        return subprocess.check_output(['git', *args])
    if baseline:
        sha = git('rev-parse', '--verify', '--end-of-options', baseline + '^{commit}').decode().strip()
        paths = git('ls-tree', '-rz', '--name-only', sha)
    else:
        paths = git('ls-files', '-z', '--cached', '--others', '--exclude-standard')
    out = Counter()
    for path in sorted(set(paths.decode().split('\0'))):
        if LAYOUT.fullmatch(path) and (baseline or Path(path).is_file()):
            out.update(scan(path, git('show', sha + ':' + path) if baseline else Path(path).read_bytes()))
    return out


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--baseline-ref', required=True, help='新改动基于的受信任 Git 提交；从仓库根目录运行')
    args = p.parse_args()
    try:
        before = inventory(args.baseline_ref)
        after = inventory()
    except (subprocess.CalledProcessError, OSError, ET.ParseError) as exc:
        print('FONT_GATE_ERROR:', exc, file=sys.stderr)
        return 2
    regressions = after - before
    for (path, tag, ident, ns, attr, value), n in sorted(regressions.items()):
        print(f'{path}: {tag} {ident or "(无 ID)"} {attr}={value} 新增 {n} 处')
    print(f'已有 {before.total()} 处；当前 {after.total()} 处；新增或变更 {regressions.total()} 处。')
    return bool(regressions)


if __name__ == '__main__':
    sys.exit(main())
