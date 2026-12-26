#!/usr/bin/env bash
# 重编封面超分 native 库 libcover_sr.so（arm64，CPU 版 ncnn）。
# CI 无 NDK 配置，.so 预编译放 app/src/main/jniLibs/arm64-v8a 随包走；
# 改 cover_sr.cpp 或升 ncnn 时本地跑本脚本重新生成。
# 用法：NDK=/path/to/android-ndk NCNN=/path/to/ncnn-android/arm64-v8a ./tools/build-cover-sr.sh
# ncnn 包：https://github.com/Tencent/ncnn/releases （android 非 Vulkan 版）
set -euo pipefail
cd "$(dirname "$0")/.."
: "${NDK:?需要 NDK 环境变量指向 android-ndk 目录}"
: "${NCNN:?需要 NCNN 环境变量指向 ncnn android 包的 arm64-v8a 目录}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang++"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
OUT="app/src/main/jniLibs/arm64-v8a/libcover_sr.so"
mkdir -p "$(dirname "$OUT")"
"$CLANG" -O3 -std=c++17 -fPIC -shared \
  -ffunction-sections -fdata-sections \
  -I"$NCNN/include" \
  app/src/main/cpp/cover_sr.cpp \
  -o "$OUT" \
  -L"$NCNN/lib" -lncnn \
  -fopenmp -static-openmp -static-libstdc++ \
  -Wl,--gc-sections -Wl,--exclude-libs,ALL \
  -landroid -llog -lm
"$STRIP" "$OUT"
ls -lh "$OUT"
