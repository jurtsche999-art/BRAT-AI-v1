#!/usr/bin/env python3
# Генератор hotwords для Sherpa-ONNX: tools/dictionary_phrases.tsv (фразы)
# + assets/synonyms.json (значения и ключи) + названия действий
# → app/src/main/assets/hotwords.txt
#
# Формат sherpa: строка = фраза, опционально ":boost" (например «фонарик:2.0»).
# Правила: только кириллица, без цифр/знаков, ≤ 500 строк, без дублей.

import json
import os
import re
import sys

MAX_LINES = 500
MAX_WORDS = 5
MAX_CHARS = 40

# Слова, которым даём усиление. Ключ — готовая фраза после нормализации.
BOOST = {
    "фонарик": 2.0,
    "будильник": 2.0,
    "напомни": 2.0,
    "телеграм": 2.0,
    "погромче": 2.0,
    "тише": 2.0,
}

FILLERS = ("слушай", "так", "ну", "э")

CYRILLIC_RE = re.compile(r"^[а-яё\- ]+$")


def load_synonyms():
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, "..", "app", "src", "main", "assets", "synonyms.json")
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


SYNONYMS = load_synonyms()


def normalize(phrase):
    text = phrase.lower().replace("ё", "е")
    text = re.sub(r"[^а-яa-z0-9\- ]", " ", text)
    text = re.sub(r"\s+", " ", text).strip()

    for _ in range(3):
        trimmed = text.strip()
        for filler in FILLERS:
            if trimmed == filler or trimmed.startswith(filler + " "):
                trimmed = trimmed[len(filler):].strip()
                break
        text = trimmed

    words = [SYNONYMS.get(w, w) for w in text.split(" ") if w]
    return " ".join(words)


def accepted(phrase):
    """Только кириллица: без латиницы, цифр и знаков; не длинная."""
    if not phrase:
        return False
    if len(phrase) > MAX_CHARS:
        return False
    if len(phrase.split(" ")) > MAX_WORDS:
        return False
    # дефис оставляем, но не в начале/конце
    if phrase.startswith("-") or phrase.endswith("-"):
        return False
    return CYRILLIC_RE.match(phrase) is not None


def read_tsv(name):
    here = os.path.dirname(os.path.abspath(__file__))
    rows = []
    with open(os.path.join(here, name), encoding="utf-8") as f:
        for line in f:
            rows.append(line.rstrip("\n").split("\t"))
    return rows


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    assets = os.path.join(here, "..", "app", "src", "main", "assets")

    rows = read_tsv("dictionary_phrases.tsv")

    phrases = [r[1] for r in rows if len(r) > 1]
    actions = [r[2] for r in rows if len(r) > 2]

    order = []
    seen = set()

    def add(raw):
        value = normalize(raw)
        if not accepted(value):
            return
        if value in seen:
            return
        seen.add(value)
        order.append(value)

    # 1. Фразы словаря — главный источник.
    for phrase in phrases:
        add(phrase)

    # 2. Названия действий (только короткие кириллические).
    for action in actions:
        add(action)

    # 3. Синонимы: ключи и значения (латиница отсеется фильтром).
    for key, value in sorted(SYNONYMS.items()):
        add(key)
        add(value)

    lines = []
    for phrase in order[:MAX_LINES]:
        boost = BOOST.get(phrase)
        lines.append(phrase + (":" + str(boost) if boost is not None else ""))

    os.makedirs(assets, exist_ok=True)
    out = os.path.join(assets, "hotwords.txt")
    with open(out, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")

    boosted = [l for l in lines if ":" in l]
    print("hotwords:", len(lines), "| boost:", len(boosted), "| отброшено:", len(phrases) + len(actions) + len(SYNONYMS) * 2 - len(order))
    print("boost-строки:", ", ".join(boosted))

    if len(lines) > MAX_LINES:
        print("ОШИБКА: больше лимита", MAX_LINES)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
