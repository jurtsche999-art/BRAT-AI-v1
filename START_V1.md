# START_V1 — вводные для пустого чата (BRAT AI v1.x)

Дата: 20.12.2026
Проект: **BRAT AI v1.x** — независимая вторая линия. v0.x (`BRAT-AI`) остаётся как есть и не трогается.
Этот документ читать целиком перед первым действием: чат пустой, вся память здесь.

---

## 0. Что важно знать про окружение (иначе всё сломается)

| Факт | Значение |
|---|---|
| Песочница | Alpine Linux через PRoot, aarch64. Нет Android SDK → **собирать APK локально нельзя** |
| Сборка | только GitHub Actions, репозиторий `jurtsche999-art/BRAT-AI-v1` (публичный) |
| Локальная компиляция | `kotlinc` **ставить самому** в `mounts/…/проект brat v1.x/work/tools/` (см. PROMPT_V1_01, шаг 2). В `/var/minis/workspace/` ничего не искать — папка чистится при перезапуске |
| DNS | сервер 95.167.167.95 иногда падает. При `Could not resolve host` писать `echo "nameserver 8.8.8.8" > /etc/resolv.conf` |
| Push | `git push` после КАЖДОГО коммита (сеть нестабильна, при потере всё локально) |
| **Источник кода v0** | `github.com/jurtsche999-art/BRAT-AI`, ветка **main** — клонируется по `$GITHUB_TOKEN`. Локальной папки `/var/minis/workspace/BRAT-AI` **не существует**, она была временной |
| Рабочая папка v1 (переживает перезапуск) | `/var/minis/mounts/_.NanoMuse/проекты/проект brat v1.x/work/` |
| Модели | `/var/minis/mounts/модели/`: `qwen2.5-1.5b-instruct-q2_k (1).gguf` (752 880 160 Б), `qwen3_4b_mixed_int4.litertlm` (2 272 935 936 Б) |

Документы v0, полезные для переноса (лежат в `_.NanoMuse/проекты/проект брат/`):
`СХЕМА_логики_BRAT_17.12.26.md` (полная схема конвейера), `ОТЧЁТ_BRAT_пошагово_18.12.26.md`, `ОТЧЁТ_TASK16_20.12.26.md`, `SLOVAR_komand_17.12.26.md`, `REPLIKI_i_otvety_16.12.26.md`.

---

## 1. Цель проекта

Голосовой помощник для Android на **новом движке** (Sherpa-ONNX вместо Vosk), **новом голосе** (Piper вместо системного TTS), с тем же характером и той же логикой «сначала правило, потом модель», что у v0.

Отличие от v0 — не «красивее», а **эксперимент**: сравнить, насколько Zipformer+hotwords лучше/хуже нашего словаря из 232 фраз, и стоит ли живой голос Piper затрат на +80 МБ.

**Главный принцип (нарушение = провал):**
1. Сначала **правила** (словарь/фонетика/интенты) — они дают 0 мс.
2. Если правило не сработало — **hotwords** в sherpa.
3. Только потом — LLM (в v1.1, отдельным профилем).
4. Любой ответ заканчивается **фактом**, а не обещанием: «Громче. Сейчас 40%.»

---

## 2. Стек (финальный, по итогам анализа)

| Слой | Что | Размер |
|---|---|---|
| STT | **sherpa-onnx 1.13.8 AAR** (GitHub Releases, не Maven) + модель `sherpa-onnx-streaming-zipformer-small-ru-vosk-2025-08-16` | AAR ~10 МБ, модель **94,9 МБ** (качается) |
| TTS | **sherpa-onnx VitsModelConfig + `ru_RU-dmitri-medium.onnx`** (63,2 МБ) **в APK**, espeak-ng-data урезанный до русского (~10–15 МБ) | ~78 МБ в APK |
| Логика v1.0 | Роутер правил (перенос из v0) + **фонетический матчинг** из Gemini-ответа | 0 МБ |
| Логика v1.1 | llama.cpp + **Qwen2.5-1.5B Q2_K** (718 МБ, уже в папке) | отдельная докачка |
| Действия | Android Intents (фонарик, приложения, громкость, будильник, поиск) — **перенос из v0 как есть** | 0 |
| Accessibility | **не в v1.0**, опция позже | — |

**Модель STT:** `https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-small-ru-vosk-2025-08-16/resolve/main/{encoder.onnx,decoder.onnx,joiner.onnx,tokens.txt,bpe.model}`
Контроль: сохранить SHA-256 каждого файла при первой успешной загрузке, далее проверять.

**Голос:** `https://huggingface.co/rhasspy/piper-voices/resolve/main/ru/ru_RU/dmitri/medium/ru_RU-dmitri-medium.onnx` (+ `.onnx.json`). Дополнительные голоса (irina / natasha / ruslan / denis) — выбор в настройках, докачиваются.

**AAR:** `https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar` → кладём в `app/libs/`, подключаем `implementation(files("libs/sherpa-onnx-1.13.8.aar"))`.

---

## 3. Что переносится из v0 без переделки (70% кода)

Копировать как есть, меняя только пакет/импорты:

- `PriorityRouter`, `DictionaryParser` + `ActionMapper`, `CommandParser` (запасной), `CommandDispatcher`
- `text/Normalizer` (с `sortKey`, `sameWords`, синонимы), `text/Stemmer`
- `action/Action.kt`, `ExecutorRegistry`, **все исполнители** (AppExecutor, UniversalAppExecutor, MusicExecutor+VolumeController, TimeExecutor, SetAlarmExecutor с `NEW_TASK` и fallback на «Часы», SetTimerExecutor, FlashlightExecutor, SayTextExecutor, IntentExecutor, WebSearchExecutor, ReadNotifications/SummarizeUnread)
- `memory/LongTermMemory`, `MemoryQueryResolver`, `MemoryFactExtractor`, `memory/QaFact`+`QaMemory`+`QaEntryParser`
- `UnderstandingLog`, `UnderstandingInsights`, `JsonCodec` (уже умеет вложенные массивы), `NotificationStore/Parser/BratNotificationListener`
- `scenario/` (ScenarioParser, ScenarioRunner, TimeWords)
- `phrases/` (PhrasesBank, PhraseBank, DynamicPhrases)
- `query/` (QuestionClassifier, SearchOffer)
- `ui/` компоненты и экраны: MainScreen, MemoryScreen, QaScreen, UnderstandingLogScreen, NotificationsScreen, SpeechScreen (переименуем в «Голос»), UnderstandingCheckScreen
- `assets/`: `commands.json`, `grammar.json` (грамматика Vosk — **не переносим**, вместо неё `hotwords.txt`), `classifier_words.json`, `triggers.json`, `qa_seed.json`, `synonyms.json`, `capabilities.json`
- `tools/gen_commands.py` (генератор словаря), `tools/dictionary_phrases.tsv`, `tools/search_offer.tsv`, `tools/search_triggers.tsv`

**Не переносим:** `speech/VoskRecognizerEngine`, `speech/AndroidRecognizerEngine` (офлайн-модель Vosk), `ModelManager` (модель Vosk), `DualPassRecognizer`, `GrammarBuilder`.

---

## 4. Что пишется с нуля

1. `speech/SherpaRecognizerEngine` — OnlineRecognizer + OnnxModelConfig, потоково, из AudioRecord 16 кГц.
2. `speech/HotwordsProvider` — сборка `hotwords.txt` из словаря + синонимов (генератор в `tools/gen_hotwords.py`).
3. `speech/PiperTtsEngine` — `OfflineTts` + VitsModelConfig, espeak-ng-data, очередь и `stop()`.
4. `speech/SherpaModelManager` — загрузка модели STT (5 файлов, SHA-256), прогресс, SAF-импорт.
5. `speech/VoiceRepository` — список голосов, докачка выбранного (dmitri в APK).
6. `matching/PhoneticMatcher` — `toPhoneticKey()` (о/а, э/и/й/ы→е, оглушение б→п в→ф г→к д→т ж→ш з→с, щ→ш, ц→с, схлопывание двойных) + Левенштейн, пороги **0.75** для приложений и **0.85** для фраз, транслит латиница↔кириллица.
7. `matching/AppIndex` — индекс установленных приложений (label + package + phoneticKey + транслит), `refresh()` при старте и по запросу.
8. Экран «Голос» в новой версии: выбор голоса, скачивание STT-модели, «Проверка понимания» (30 фраз), сравнение с v0.

---

## 5. Правила проекта (жёсткие)

1. **Один промт — один коммит (или 2–3 крупных шага).** Пушить после каждого.
2. **APK собирается ТОЛЬКО в финальном промте.** После промежуточных — только локальная компиляция `kotlinc` + JVM-тесты (это бесплатно и ловит 90% ошибок).
3. Никаких новых Gradle-зависимостей, кроме `sherpa-onnx.aar` (файлом) и `junit` для тестов.
4. Никаких пустых `catch` — логировать через `android.util.Log.w("BRAT", ...)`.
5. Не менять контракты `Action`, `ExecutionResult`, `ExecutorRegistry`, `PriorityRouter` — только использовать.
6. Каждое изменение в `handlePhrase` сопровождается тестами: «открой телеграм» → приложение, «что пишут в телеграме» → уведомления, «громче» → громкость.
7. Модели — только через SHA-256; чужие файлы не принимаются.
8. Приватность: всё на телефоне, `allowBackup="false"`, журнал наружу не уходит.
9. **Никаких обещаний без действия** (иначе фразу убираем или делаем честной).

---

## 6. Подпись и applicationId

- `applicationId = "com.bratai.assistant.v1"` — **новый пакет**, ставится рядом с v0 (`com.bratai.assistant.fork`).
- **Новый keystore** для v1: `brat-v1-release.jks`, alias `brat-v1`, пароль в файле рядом с проектом (не в репо).
- Секреты нового репо: `BRAT_V1_KEYSTORE_BASE64`, `BRAT_V1_KEYSTORE_PASSWORD` (не переиспользовать имена v0).
- CI: `app/build.gradle.kts` читает `System.getenv("BRAT_V1_KEYSTORE_PASSWORD")`, файл создаётся из секрета в шаге сборки.

---

## 7. Структура репозитория

```
BRAT-AI-v1/
  app/libs/sherpa-onnx-1.13.8.aar          # в репо (10 МБ)
  app/src/main/assets/
      espeak-ng-data/                       # урезано до ru
      dmitri/ru_RU-dmitri-medium.onnx(.json)# 63 МБ в репо (через Git LFS или обычным коммитом)
      commands.json / classifier_words.json / triggers.json / qa_seed.json / synonyms.json / capabilities.json
  app/src/main/java/com/bratai/assistant/...
  tools/gen_commands.py, gen_hotwords.py, dictionary_phrases.tsv...
  .github/workflows/blank.yml
  README.md
  START_V1.md (этот файл)
```

**Важно про 63 МБ голоса в git:** публичный репо выдержит (лимит файла 100 МБ), но клоны тяжёлые. Альтернатива — качать голос при первой сборке в CI (`curl` в workflow) и не держать в репо. **Решение: качать в CI**, в репо кладём только `urls.json` с ссылками и SHA-256.

---

## 8. Порядок промтов

| № | Промт | Что делает | Проверка в конце |
|---|---|---|---|
| 1 | `PROMPT_V1_01_skelet.md` | репо, структура, перенос базы v0, ключи, CI без APK | локальная компиляция, JVM-тесты перенесённые |
| 2 | `PROMPT_V1_02_sherpa-stt.md` | SherpaRecognizerEngine + загрузка модели + hotwords | тесты парсера hotwords; на устройстве — распознаёт |
| 3 | `PROMPT_V1_03_piper-tts.md` | PiperTtsEngine + голоса + экран выбора | тесты очереди; на устройстве — говорит Dmitri |
| 4 | `PROMPT_V1_04_phonetic.md` | PhoneticMatcher + AppIndex, сращивание с AppMatcher | тесты фонетики (ютьюб→YouTube, телега→Telegram) |
| 5 | `PROMPT_V1_05_compare.md` | экран «Проверка понимания» + сравнение v0/v1 на 30 фразах | таблица точности |
| 6 | `PROMPT_V1_06_llm.md` | llama.cpp + Qwen1.5B как опция (профиль Full) | тест на «вне словаря» |
| 7 | `PROMPT_V1_07_final-apk.md` | финальная сборка APK + отчёт | 19/19 регрессии, APK, отчёт |

Каждый промт заканчивается разделом **«СТОП. Проверь себя»**: список того, что проверить, прежде чем идти дальше (тесты, компиляция, регрессия, что не сломано).

---

## 9. Критерии успеха v1.0

1. APK ставится рядом с v0, не конфликтует.
2. «Брат, открой телеграм» работает без интернета (Sherpa офлайн).
3. Голос — Dmitri (Piper), без робота, отвечает < 1 с после распознавания.
4. 19/19 фраз регрессии (таблица из TASK_16) проходят.
5. Модели: APK ~90 МБ, STT качается (95 МБ) с проверкой SHA-256.
6. Ни одного пустого catch, ни одной фразы-обещания без действия.
7. Сравнение с v0 на 30 фразах записано цифрами в отчёт.

---

## 10. Что явно НЕ делаем

- фоновое прослушивание / wake-word (в v0 отказались осознанно — на POCO микрофон убивает система);
- AccessibilityService (только опция в v1.1+);
- Piper-финетюнинг, свои голоса;
- замену Vosk в v0 (v0 остаётся как есть);
- любые сетевые API (никаких облачных LLM/STT).