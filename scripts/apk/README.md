# 签名前无损重压三架构原生库

减少 APK 下载体积，不改变解压后的 ELF、JNI、解码器或运行内存。支持通用包和三个分架构包：`armeabi-v7a`、`arm64-v8a`、`x86`。工具名沿用旧入口；**显式调用**才生效，默认 Gradle、签名密钥和正式发版流程不变。

```sh
python3 scripts/apk/repack_aux_libraries.py unsigned.apk smaller-unsigned.apk \
  --zipalign "$ANDROID_HOME/build-tools/34.0.0/zipalign"
```

使用 Python 3、Info-ZIP 的 `zip` 和同一版 Android SDK 的 `zipalign` / `aapt2`。只输入可信的未签名构建，再通过正常流程签名、验签；不可对签好的 APK 直接运行。输出路径必须不存在。

1. 校验原生库均已 DEFLATE 存放，应用清单未禁用提取。对任意 STORE 原生库、含签名块或 v1 签名、重复路径、无法确定的清单值拒绝处理；不转换需要内存映射的库。
2. 对支持架构下所有标准 `lib*.so`（不限定库名）试压；结果仍为 DEFLATE 且严格变小才替换。已最优、可能转成 STORE 的条目、其他架构与非库条目保留原压缩流。
3. 对齐并验证全部条目名称、压缩方式、长度、CRC 和解压 SHA-256；未替换条目连压缩流也逐项核对。无净收益不输出。重跑相同输入和工具链生成相同未签名输出。

运行回归：`ZIPALIGN="$ANDROID_HOME/build-tools/34.0.0/zipalign" python3 -m unittest discover -s scripts/apk`。

## 实测：exp.4 共存通用 Debug

同一份本地未签名对照包（2,105 条目，清单 `extractNativeLibs=true`），Info-ZIP 3.0 + Android Build Tools 34.0.0。以下均为字节，列出全部 14 个原生库；中间两列仅为原生库在 ZIP 内的数据，不含对齐及签名。

| ABI | 库 | ELF 原始 | ZIP 之前 | ZIP 之后 | 省 |
| --- | --- | ---: | ---: | ---: | ---: |
| arm64-v8a | libbrotli.so | 812,992 | 404,961 | 382,970 | 21,991 |
| arm64-v8a | libijkffmpeg.so | 3,038,152 | 1,531,252 | 1,466,959 | 64,293 |
| arm64-v8a | libijkplayer.so | 381,624 | 169,203 | 157,275 | 11,928 |
| arm64-v8a | libijksdl.so | 175,800 | 68,381 | 61,225 | 7,156 |
| armeabi-v7a | libbrotli.so | 609,960 | 309,643 | 296,963 | 12,680 |
| armeabi-v7a | libijkffmpeg.so | 4,403,976 | 2,230,157 | 2,124,886 | 105,271 |
| armeabi-v7a | libijkplayer.so | 260,996 | 135,895 | 129,112 | 6,783 |
| armeabi-v7a | libijksdl.so | 218,836 | 102,547 | 97,992 | 4,555 |
| armeabi-v7a | libndkbitmap.so | 13,452 | 6,714 | 6,474 | 240 |
| x86 | libbrotli.so | 777,504 | 358,312 | 336,083 | 22,229 |
| x86 | libijkffmpeg.so | 6,218,076 | 2,730,217 | 2,475,981 | 254,236 |
| x86 | libijkplayer.so | 396,432 | 183,906 | 168,075 | 15,831 |
| x86 | libijksdl.so | 625,480 | 251,103 | 221,536 | 29,567 |
| x86 | libndkbitmap.so | 9,260 | 3,098 | 2,929 | 169 |

- ARM32：2,784,956 → 2,655,427，省 129,529；ARM64：2,173,797 → 2,068,429，省 105,368；x86：3,526,636 → 3,204,604，省 322,032。
- SO 压缩数据共省 556,929 字节。未签名 APK 22,284,519 → 21,727,591 字节；含对齐后实际省 556,928 字节。解压后的每个 SO 字节不变，不是 ELF 裁剪或播放提速。
- 实验共存包重新使用原测试证书签名，保留 v1/v2、minSdk 19 和三个 ABI。真实包的全部 2,105 个非签名条目与原签名 APK 解压内容一致。同一签名工具和命令对两份未签名输入签名后，22,464,014 → 21,906,958 字节；签名容器差额不是额外的 SO 收益。未变更正式版本、签名或发布任何 Release。
