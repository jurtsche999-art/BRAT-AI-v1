#!/bin/sh
# AAR sherpa-onnx для сборки APK BRAT v1.
#
# Почему 1.12.13: t-one есть только в streaming-распознавателе
# (online-t-one-ctc-model.cc, CHANGELOG 1.12.13). Offline nemo_ctc требует
# vocab_size и вызывает exit(255) — именно так падала v83.
# В ветке 1.13.x поля t_one_ctc в OnlineModelConfig нет, поэтому берём
# последний выпуск 1.12 с этим полем.
set -e

DIR="$1"
[ -z "$DIR" ] && DIR="app/libs"
mkdir -p "$DIR"

VERSION="1.12.13"
TARGET="$DIR/sherpa-onnx-$VERSION.aar"
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VERSION/sherpa-onnx-$VERSION.aar"

if [ -s "$TARGET" ]; then
    echo "sherpa $VERSION: уже есть ($(stat -c %s "$TARGET") байт)"
    exit 0
fi

echo "sherpa $VERSION: качаю $URL"
curl -fL --retry 3 --retry-delay 5 -o "$TARGET.part" "$URL"
mv "$TARGET.part" "$TARGET"
echo "sherpa $VERSION: $(stat -c %s "$TARGET") байт"

# Проверка, что в классе действительно есть поле t_one_ctc.
CHECK="$(mktemp -d)"
if unzip -o -q "$TARGET" classes.jar -d "$CHECK" 2>/dev/null \
    && unzip -o -q "$CHECK/classes.jar" -d "$CHECK/cls" 2>/dev/null \
    && [ -f "$CHECK/cls/com/k2fsa/sherpa/onnx/OnlineToneCtcModelConfig.class" ]; then
    echo "sherpa $VERSION: поле t-one на месте"
else
    echo "sherpa $VERSION: НЕТ OnlineToneCtcModelConfig — проверь версию" >&2
    rm -rf "$CHECK"
    exit 1
fi
rm -rf "$CHECK"
