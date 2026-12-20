#!/usr/bin/env python3
# Генератор словаря команд: tools/dictionary_phrases.tsv и search-файлы
# → assets/commands.json, assets/search_offer.json, assets/triggers.json.
# JSON руками не править — только перегенерация.

import json
import os
import re
import sys


def load_synonyms():
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, "..", "app", "src", "main", "assets", "synonyms.json")
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


SYNONYMS = load_synonyms()

FILLERS = ("слушай", "так", "ну", "э")


def normalize(phrase):
    """Та же нормализация, что text/Normalizer.kt (без активатора в конце)."""
    text = phrase.lower().replace("ё", "е")
    text = re.sub(r"[^а-яa-z0-9\s]", " ", text)
    text = re.sub(r"\s+", " ", text).strip()

    text = re.sub(r"^э\s*й\s+брат\b", "", text)
    text = re.sub(r"^братан\b", "", text)
    text = re.sub(r"^брат\b", "", text)

    for _ in range(3):
        trimmed = text.strip()
        for filler in FILLERS:
            if trimmed == filler or trimmed.startswith(filler + " "):
                trimmed = trimmed[len(filler):].strip()
                break
        text = trimmed

    words = [SYNONYMS.get(w, w) for w in text.strip().split(" ") if w]
    return " ".join(words)


def read_tsv(name):
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, name)
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            rows.append(parts)
    return rows


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    assets = os.path.join(here, "..", "app", "src", "main", "assets")

    os.makedirs(assets, exist_ok=True)

    # 1. Основные команды: группировка по действию.
    #    Внутри действия фразы хранятся списком.
    by_action = {}
    action_order = []

    for parts in read_tsv("dictionary_phrases.tsv"):
        section, phrase, action = parts[0], parts[1], parts[2]

        # Сброс будильника и авиарежим не реализуем — генератор их не выдаёт.
        lowered = phrase.lower()
        if "сбросить будильник" in lowered or "сброс будильник" in lowered \
                or "авиарежим" in lowered or "авиа режим" in lowered:
            continue

        phrase = normalize(phrase)
        if not phrase:
            continue

        if action not in by_action:
            by_action[action] = {"phrases": [], "action": action, "section": section}
            action_order.append(action)
        if phrase not in by_action[action]["phrases"]:
            by_action[action]["phrases"].append(phrase)

    commands = [by_action[a] for a in action_order]

    with open(os.path.join(assets, "commands.json"), "w", encoding="utf-8") as f:
        json.dump(commands, f, ensure_ascii=False, indent=1)

    # 2. Предложение поиска: фразы-триггеры вопросов.
    offer = [normalize(p) for p, a in read_tsv("search_offer.tsv") if normalize(p)]

    with open(os.path.join(assets, "search_offer.json"), "w", encoding="utf-8") as f:
        json.dump(offer, f, ensure_ascii=False, indent=1)

    # 3. Триггеры да/нет.
    yes = []
    no = []
    for sec, phrase, action in read_tsv("search_triggers.tsv"):
        normalized = normalize(phrase)
        if not normalized:
            continue
        if sec == "ответ-да":
            yes.append(normalized)
        else:
            no.append(normalized)

    with open(os.path.join(assets, "triggers.json"), "w", encoding="utf-8") as f:
        json.dump({"yes": yes, "no": no}, f, ensure_ascii=False, indent=1)

    print("команд:", len(commands), "| offer:", len(offer), "| да:", len(yes), "| нет:", len(no))


if __name__ == "__main__":
    sys.exit(main())