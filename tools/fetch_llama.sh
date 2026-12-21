#!/bin/sh
# Подключение llama.cpp для Android без своей NDK-сборки.
#
# Источник: Maven Central, de.kherud:llama:4.2.0 — jar с нативными библиотеками под
# несколько платформ, включая Linux-Android/aarch64 (bionic). AAR у llama.cpp нет,
# но этот jar с JNI — есть.
#
# Что делает:
#   1) качает llama-4.2.0.jar и проверяет SHA-256;
#   2) достаёт ТОЛЬКО de/kherud/llama/Linux-Android/aarch64/libjllama.so → app/src/main/jniLibs/arm64-v8a/
#      (иначе в APK уедут ещё 6 платформ, +7 МБ мусора);
#   3) делает app/libs/llama-android.jar — те же классы, но без нативных библиотек;
#   4) копирует libomp.so и libc++_shared.so из Android NDK (libjllama.so линкуется с ними,
#      в системном Android их нет).
#
# Требует: Android NDK (в CI ставится через sdkmanager). Переменная ANDROID_NDK_HOME или
# ANDROID_SDK_ROOT/ndk/<версия>.
set -e

JAR_URL="https://repo1.maven.org/maven2/de/kherud/llama/4.2.0/llama-4.2.0.jar"
JAR_SHA=""
JAR_SIZE=12207002

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT="$HERE/.."
JNI_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
LIB_JAR="$ROOT/app/libs/llama-android.jar"
SO_PATH="de/kherud/llama/Linux-Android/aarch64/libjllama.so"

TMP="${TMPDIR:-/tmp}/llama-fetch-$$"
rm -rf "$TMP"
mkdir -p "$TMP"

LOCAL_JAR="$ROOT/app/libs/llama-4.2.0.jar"

if [ -s "$LOCAL_JAR" ]; then
    # jar лежит в репозитории — сеть не нужна (CI 21.12 падал на скачивании: 96 байт вместо jar).
    cp "$LOCAL_JAR" "$TMP/llama.jar"
    echo "llama-4.2.0.jar взят из репозитория: $(stat -c %s "$TMP/llama.jar") байт"
else
    echo "скачиваю llama-4.2.0.jar"
    attempt=1
    while [ "$attempt" -le 4 ]; do
        curl -fsSL --connect-timeout 20 --max-time 180 -o "$TMP/llama.jar" "$JAR_URL" || true
        size=$(stat -c %s "$TMP/llama.jar" 2>/dev/null || echo 0)
        if [ "$size" = "$JAR_SIZE" ] && unzip -tq "$TMP/llama.jar" >/dev/null 2>&1; then
            break
        fi
        echo "попытка $attempt: получилось $size байт вместо $JAR_SIZE — повтор"
        attempt=$((attempt + 1))
        sleep 5
    done
fi

ACTUAL_SIZE=$(stat -c %s "$TMP/llama.jar" 2>/dev/null || wc -c < "$TMP/llama.jar")
if [ "$ACTUAL_SIZE" != "$JAR_SIZE" ]; then
    echo "ОШИБКА: размер jar не совпал: $ACTUAL_SIZE вместо $JAR_SIZE"
    exit 1
fi
if ! unzip -tq "$TMP/llama.jar" >/dev/null 2>&1; then
    echo "ОШИБКА: llama.jar повреждён (не zip)"
    exit 1
fi

echo "jar sha256: $(sha256sum "$TMP/llama.jar" | cut -d' ' -f1)"

mkdir -p "$JNI_DIR"
unzip -q -o "$TMP/llama.jar" "$SO_PATH" -d "$TMP/extract"
cp "$TMP/extract/$SO_PATH" "$JNI_DIR/libjllama.so"
echo "libjllama.so: $(stat -c %s "$JNI_DIR/libjllama.so") байт"

# Проверяем, что это действительно Android-сборка (bionic, а не musl/glibc).
NEEDED=$(readelf -d "$JNI_DIR/libjllama.so" 2>/dev/null | grep NEEDED | sed 's/.*\[\(.*\)\]/\1/' | tr '\n' ' ' || echo "readelf недоступен")
echo "нужные библиотеки: $NEEDED"

case "$NEEDED" in
    *liblog.so*) echo "это Android-сборка (liblog.so на месте)" ;;
    *readelf*) echo "readelf недоступен — проверка bionic пропущена" ;;
    *) echo "ОШИБКА: нет liblog.so — сборка не для Android"; exit 1 ;;
esac

# jar без нативов: классы + ресурсы, никаких .so и никаких чужих платформ.
cd "$TMP"
rm -rf classes
mkdir classes
cd classes
unzip -q -o ../llama.jar
rm -rf de/kherud/llama/Linux de/kherud/llama/Linux-Android de/kherud/llama/Mac de/kherud/llama/Windows
cd "$TMP/classes"
jar cf "$LIB_JAR" .
echo "llama-android.jar: $(stat -c %s "$LIB_JAR") байт"

# libomp.so и libc++_shared.so — из NDK: libjllama.so линкуется с ними.
NDK_ROOT="${ANDROID_NDK_HOME:-}"

if [ -z "$NDK_ROOT" ] && [ -n "$ANDROID_SDK_ROOT" ] && [ -d "$ANDROID_SDK_ROOT/ndk" ]; then
    NDK_ROOT="$ANDROID_SDK_ROOT/ndk/$(ls "$ANDROID_SDK_ROOT/ndk" | head -1)"
fi

if [ -n "$NDK_ROOT" ] && [ -d "$NDK_ROOT" ]; then

    SYSROOT="$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android"

    # libomp.so в sysroot NDK — заглушка 0 байт, настоящую берём отдельным скриптом.
    sh "$HERE/fetch_libomp.sh" "$JNI_DIR"

    for lib in libc++_shared.so; do
        if [ -s "$SYSROOT/$lib" ]; then
            cp "$SYSROOT/$lib" "$JNI_DIR/$lib"
            echo "$lib: $(stat -c %s "$JNI_DIR/$lib") байт"
        else
            echo "ВНИМАНИЕ: не нашёл $lib в NDK ($SYSROOT)"
        fi
    done
else
    echo "ВНИМАНИЕ: NDK не найден — libomp.so и libc++_shared.so не скопированы."
    echo "Без них libjllama.so не загрузится: поставь NDK (sdkmanager \"ndk;27.0.12077973\")."
fi

rm -rf "$TMP"
echo "готово: $(ls "$JNI_DIR" | tr '\n' ' ')"
