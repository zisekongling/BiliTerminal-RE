# 可选：签名前无损重压辅助库

这一步只减少 APK 中少数 ZIP 条目占用的字节，不裁剪解码器、编码器或 JNI 接口，也不会减少安装后解压出的库大小。仅用于本项目自建的、尚未签名且全部原生库都已用 DEFLATE 存放的 APK；默认 Gradle 和发版流程不调用它。

```sh
python3 scripts/apk/repack_aux_libraries.py unsigned.apk smaller-unsigned.apk \
  --zipalign "$ANDROID_HOME/build-tools/34.0.0/zipalign"
```

依赖 Python 3、Info-ZIP 的 `zip`、Android SDK 的 `zipalign`。只处理支持的 ABI 下已经压缩的 `libbrotli.so`、`libndkbitmap.so`。工具自行重新对齐并校验，逐条对比解压内容、压缩方式以及其他条目的原始压缩数据。遇到已签名、以未压缩方式存放原生库、有重复 ZIP 条目或体积不减时拒绝输出。输出路径必须是新文件。需要分发时，请再通过正常流程签名和验签，不能在签名后运行。

运行测试：`ZIPALIGN="$ANDROID_HOME/build-tools/34.0.0/zipalign" python3 -m unittest discover -s scripts/apk`。
