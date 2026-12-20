#!/bin/sh
# Скачивание и распаковка голоса Piper (Dmitri) в APK-assets.
# Запускается в CI перед сборкой. В репозитории голоса НЕТ — только ссылки и SHA-256.
#
# Результат: app/src/main/assets/piper/dmitri/{ru_RU-dmitri-medium.onnx,tokens.txt,...,espeak-ng-data/}
# espeak-ng-data урезается до ru/en: словари ru/en, lang/zle/ru*, lang/gmw/en*, общие phontab/phondata*.
set -e

VOICE=dmitri
ARCHIVE_NAME=vits-piper-ru_RU-dmitri-medium
ARCHIVE_SHA=c86d0803737de13d441923ff3b3f309482fab8d7af3ec85949942809eb9a3660
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$ARCHIVE_NAME.tar.bz2"

HERE=$(cd "$(dirname "$0")" && pwd)
DEST="$HERE/../app/src/main/assets/piper/$VOICE"

if [ -f "$DEST/ru_RU-$VOICE-medium.onnx" ] && [ -d "$DEST/espeak-ng-data" ]; then
    echo "голос $VOICE уже на месте: $(du -sh "$DEST" | cut -f1)"
    exit 0
fi

TMP="${TMPDIR:-/tmp}/piper-fetch-$$"
rm -rf "$TMP"
mkdir -p "$TMP"
trap 'rm -rf "$TMP"' EXIT

echo "скачиваю $ARCHIVE_NAME.tar.bz2"
curl -sSL -o "$TMP/voice.tar.bz2" "$URL"

ACTUAL_SHA=$(sha256sum "$TMP/voice.tar.bz2" | cut -d' ' -f1)
if [ "$ACTUAL_SHA" != "$ARCHIVE_SHA" ]; then
    echo "ОШИБКА: SHA-256 архива не совпал: $ACTUAL_SHA"
    exit 1
fi

tar xjf "$TMP/voice.tar.bz2" -C "$TMP"

rm -rf "$DEST"
mkdir -p "$DEST"

SRC="$TMP/$ARCHIVE_NAME"

cp "$SRC/ru_RU-$VOICE-medium.onnx" "$DEST/"
cp "$SRC/tokens.txt" "$DEST/"
cp "$SRC/ru_RU-$VOICE-medium.onnx.json" "$DEST/" 2>/dev/null || true

cp -r "$SRC/espeak-ng-data" "$DEST/espeak-ng-data"

# Урезаем espeak-ng-data: только ru и en.
cd "$DEST/espeak-ng-data"

find . -maxdepth 1 -name '*_dict' ! -name 'ru_dict' ! -name 'en_dict' -delete

for dir in lang/*; do
    case "$(basename "$dir")" in
        zle|gmw) ;;
        *) rm -rf "$dir" ;;
    esac
done

find lang -mindepth 2 -maxdepth 2 -type d | while read -r path; do
    case "$(basename "$path")" in
        ru|ru-LV|ru-cl|en|en-US|en-GB-scotland|en-GB-x-gbclan|en-GB-x-gbcwmd|en-GB-x-rp|en-029|en-US-nyc) ;;
        *) rm -rf "$path" ;;
    esac
done

# Пустые каталоги языковых групп, где ничего не осталось.
find lang -mindepth 1 -maxdepth 1 -type d -empty -delete

cd "$HERE"

echo "espeak-ng-data: $(du -sh "$DEST/espeak-ng-data" | cut -f1)"
echo "голос $VOICE: $(du -sh "$DEST" | cut -f1) ($(find "$DEST" -type f | wc -l) файлов)"
