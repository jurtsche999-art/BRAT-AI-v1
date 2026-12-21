#!/bin/sh
# libomp.so для llama.cpp (Android arm64).
#
# В NDK r27 libomp.so в sysroot — пустая заглушка (0 байт), а нужная библиотека
# собирается компилятором из libomp.a. Поэтому готовую берём с GitHub Actions runner
# (там установлен реальный NDK с собранным libomp.so), а если её нет — берём заглушку 0 байт
# НЕЛЬЗЯ, поэтому падаем честно.
#
# Использование: sh tools/fetch_libomp.sh <каталог jniLibs/arm64-v8a>
set -e

TARGET_DIR="$1"
if [ -z "$TARGET_DIR" ]; then
    echo "укажи каталог: sh tools/fetch_libomp.sh <jniLibs/arm64-v8a>"
    exit 1
fi

mkdir -p "$TARGET_DIR"

# 1. Готовая библиотека, если runner её уже собрал (Linux x86_64-хост).
for candidate in \
    "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.so" \
    "/usr/local/lib/android/sdk/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.so" \
    "/usr/lib/android-sdk/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.so" \
    "${ANDROID_SDK_ROOT}/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.so"
do
    for found in $candidate; do
        if [ -s "$found" ]; then
            cp "$found" "$TARGET_DIR/libomp.so"
            echo "libomp.so: $(stat -c %s "$TARGET_DIR/libomp.so") байт (из $found)"
            exit 0
        fi
    done
done

# 2. Резерв: собрать из libomp.a, если есть clang.
for static in \
    "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.a" \
    "/usr/local/lib/android/sdk/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/*/lib/linux/aarch64/libomp.a"
do
    for found in $static; do
        if [ -s "$found" ]; then
            TARGET="$(dirname "$found")/../../../../../bin/clang"
            TARGET_TRIPLE="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android21-clang"
            if [ -x "$TARGET_TRIPLE" ]; then
                "$TARGET_TRIPLE" -shared -o "$TARGET_DIR/libomp.so" -Wl,--whole-archive "$found" -Wl,--no-whole-archive -static-libgcc
                echo "libomp.so собрана из $found: $(stat -c %s "$TARGET_DIR/libomp.so") байт"
                exit 0
            fi
        fi
    done
done

echo "ОШИБКА: libomp.so для aarch64 не найдена — libjllama.so не загрузится"
echo "искал в: $ANDROID_NDK_HOME, /usr/local/lib/android/sdk/ndk, $ANDROID_SDK_ROOT"
exit 1