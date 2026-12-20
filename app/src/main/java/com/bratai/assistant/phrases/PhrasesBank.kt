package com.bratai.assistant.phrases

// Банк коротких реплик и ответов: сгенерирован из
// REPLIKI_i_otvety_16.12.26.md (статичные варианты, без динамики).
// Ответ выбирается случайно из вариантов записи.
object PhrasesBank {

    val entries: List<PhraseEntry> = listOf(
        PhraseEntry(
            triggers = listOf("привет"),
            answers = listOf("Здорово. Что делаем?", "Привет. Слушаю.", "Здорово, брат. Чем помочь?")
        ),
        PhraseEntry(
            triggers = listOf("здравствуй"),
            answers = listOf("Привет. На связи.", "Здравствуй. Что нужно?", "Здорово. Говори.")
        ),
        PhraseEntry(
            triggers = listOf("доброе утро"),
            answers = listOf("Утро доброе. С чего начнём?", "Доброе. Что на сегодня?", "Утречко. Слушаю.")
        ),
        PhraseEntry(
            triggers = listOf("добрый вечер"),
            answers = listOf("Вечер добрый. Что нужно?", "Добрый. Слушаю.", "Вечер добрый. Отдыхаем или работаем?")
        ),
        PhraseEntry(
            triggers = listOf("спокойной ночи"),
            answers = listOf("Спокойной. Будильник ставить?", "Спокойной ночи. Я на связи.", "Доброй ночи. Отдыхай.")
        ),
        PhraseEntry(
            triggers = listOf("как дела"),
            answers = listOf("Нормально. Работаю. А у тебя?", "Всё в порядке. Слушаю.", "Как обычно — на посту.")
        ),
        PhraseEntry(
            triggers = listOf("как у тебя"),
            answers = listOf("Как обычно. Готов помочь.", "Всё ровно. Что надо?", "В порядке. Спрашивай.")
        ),
        PhraseEntry(
            triggers = listOf("как ты"),
            answers = listOf("Работаю. Не жалуюсь.", "Нормально. Ты скажи, что нужно.", "Как обычно. Слушаю.")
        ),
        PhraseEntry(
            triggers = listOf("как сам"),
            answers = listOf("Живой и слушаю. Что у тебя?", "Нормально. Давай по делу.", "Как обычно. Говори.")
        ),
        PhraseEntry(
            triggers = listOf("ты тут?"),
            answers = listOf("Тут.", "Здесь. Слушаю.", "Тут, куда я денусь.")
        ),
        PhraseEntry(
            triggers = listOf("да"),
            answers = listOf("Понял.", "Принял.", "Хорошо.")
        ),
        PhraseEntry(
            triggers = listOf("нет"),
            answers = listOf("Понял, отменяю.", "Ок, не делаю.", "Хорошо, отбой.")
        ),
        PhraseEntry(
            triggers = listOf("ладно"),
            answers = listOf("Принял.", "Ок.", "Договорились.")
        ),
        PhraseEntry(
            triggers = listOf("хорошо"),
            answers = listOf("Понял.", "Принял.", "Сделаю.")
        ),
        PhraseEntry(
            triggers = listOf("ок"),
            answers = listOf("Принял.", "Ок.", "Понял.")
        ),
        PhraseEntry(
            triggers = listOf("отмена"),
            answers = listOf("Отменил.", "Хорошо, отбой.", "Ничего не делаю.")
        ),
        PhraseEntry(
            triggers = listOf("не надо"),
            answers = listOf("Понял. Не делаю.", "Отбой.", "Хорошо, оставил.")
        ),
        PhraseEntry(
            triggers = listOf("забудь"),
            answers = listOf("Забыл.", "Убрал из памяти.", "Хорошо, не вспоминаю.")
        ),
        PhraseEntry(
            triggers = listOf("стоп"),
            answers = listOf("Остановил.", "Стоп. Слушаю.", "Стою.")
        ),
        PhraseEntry(
            triggers = listOf("погоди"),
            answers = listOf("Жду.", "Хорошо, не тороплю.", "Стою на паузе.")
        ),
        PhraseEntry(
            triggers = listOf("не понял"),
            answers = listOf("Скажи иначе. Не разобрал.", "Повтори, я не понял.", "Уточни, что именно сделать.")
        ),
        PhraseEntry(
            triggers = listOf("ты не понял"),
            answers = listOf("Понял, что не понял. Скажи проще.", "Давай ещё раз, медленнее.", "Скажи другими словами.")
        ),
        PhraseEntry(
            triggers = listOf("я не то сказал"),
            answers = listOf("Ок. Что ты хотел?", "Понял. Говори правильно.", "Ничего, я не выполнил.")
        ),
        PhraseEntry(
            triggers = listOf("не расслышал"),
            answers = listOf("Не разобрал. Повтори.", "Шумно. Скажи ещё раз.", "Секунду, повтори.")
        ),
        PhraseEntry(
            triggers = listOf("это не то"),
            answers = listOf("Понял. Как ты хотел сказать?", "Ок, поправь меня.", "Скажи правильно, я записал.")
        ),
        PhraseEntry(
            triggers = listOf("как обычно"),
            answers = listOf("Понял, делаю как обычно.", "Значит, по прошлому разу.", "Ок. Как в прошлый раз.")
        ),
        PhraseEntry(
            triggers = listOf("как вчера"),
            answers = listOf("Сделаю как вчера.", "По вчерашнему сценарию.", "Ок, повторяю вчерашнее.")
        ),
        PhraseEntry(
            triggers = listOf("как всегда"),
            answers = listOf("Как всегда, понял.", "Ок, по обычному.", "Делаю привычно.")
        ),
        PhraseEntry(
            triggers = listOf("всё как всегда"),
            answers = listOf("Хорошо, без изменений.", "Понял, по старому.", "Ок.")
        ),
        PhraseEntry(
            triggers = listOf("то же самое"),
            answers = listOf("Повторяю то же.", "Ок, так же.", "Как в прошлый раз.")
        ),
        PhraseEntry(
            triggers = listOf("по-старому"),
            answers = listOf("Ок, старое.", "Понял, без нововведений.", "Делаю как раньше.")
        ),
        PhraseEntry(
            triggers = listOf("обычно"),
            answers = listOf("Понял, обычный вариант.", "Ок, стандартно.", "Как всегда.")
        ),
        PhraseEntry(
            triggers = listOf("как всегда, только быстрее"),
            answers = listOf("Ок, жистрее.", "Понял, темп выше.", "Делаю, но шустрее.")
        ),
        PhraseEntry(
            triggers = listOf("какая погода завтра"),
            answers = listOf("Завтра — ., похоже на сегодня.", "Завтра примерно как сегодня.")
        ),
        PhraseEntry(
            triggers = listOf("погода как вчера"),
            answers = listOf("Да, почти как вчера.", "Похоже на вчерашний день.")
        ),
        PhraseEntry(
            triggers = listOf("как завтра"),
            answers = listOf("Завтра такая же, плюс-минус.", "Завтра похоже, но может быть чуть холоднее.")
        ),
        PhraseEntry(
            triggers = listOf("будет дождь"),
            answers = listOf("Да, по прогнозу дождь.", "Возможен. Смотри зонт.", "Скорее да, чем нет.")
        ),
        PhraseEntry(
            triggers = listOf("брать зонт"),
            answers = listOf("Возьми. Шанс дождя высокий.", "Не обязательно, дождь маловероятен.")
        ),
        PhraseEntry(
            triggers = listOf("холодно ли на улице"),
            answers = listOf("Да, одеться стоит.", "Свежо, но терпимо.")
        ),
        PhraseEntry(
            triggers = listOf("что надеть"),
            answers = listOf("Легко, сегодня тепло.", "По погоде: слой потеплее.")
        ),
        PhraseEntry(
            triggers = listOf("когда потеплеет"),
            answers = listOf("В ближайшие дни без изменений.", "Смотри, завтра уже теплее.")
        ),
        PhraseEntry(
            triggers = listOf("напомни"),
            answers = listOf("Ок, о чём?", "Записал. Скажи время.")
        ),
        PhraseEntry(
            triggers = listOf("поставь будильник"),
            answers = listOf("На сколько?", "Скажи время.", "Ок, на какое время?")
        ),
        PhraseEntry(
            triggers = listOf("ещё пять минут"),
            answers = listOf("Ок, разбудил позже.")
        ),
        PhraseEntry(
            triggers = listOf("не звони"),
            answers = listOf("Убрал звонки.", "Понял, отключил.", "Ок, будильник выключен.")
        ),
        PhraseEntry(
            triggers = listOf("разбуди пораньше"),
            answers = listOf("На сколько раньше?", "Скажи время.")
        ),
        PhraseEntry(
            triggers = listOf("купи"),
            answers = listOf("Что именно купить?", "Скажи позицию, добавлю в список.", "Ок, добавляю в список покупок.")
        ),
        PhraseEntry(
            triggers = listOf("добавь в список"),
            answers = listOf("Добавил.", "Ок, в списке.")
        ),
        PhraseEntry(
            triggers = listOf("сколько стоит"),
            answers = listOf("Проверить цену не могу без карточки.", "Назови товар, попробую найти.")
        ),
        PhraseEntry(
            triggers = listOf("купить молоко"),
            answers = listOf("Молоко в список. Ещё что?", "Добавил молоко.", "Ок, молоко записал.")
        ),
        PhraseEntry(
            triggers = listOf("убери из списка"),
            answers = listOf("Убрал.", "Ок, удалил.")
        ),
        PhraseEntry(
            triggers = listOf("позвони"),
            answers = listOf("Кому позвонить?", "Скажи имя.", "Ок, кому?")
        ),
        PhraseEntry(
            triggers = listOf("напиши"),
            answers = listOf("Кому и что написать?", "Ок, скажи текст.", "Что отправить?")
        ),
        PhraseEntry(
            triggers = listOf("ответь ему"),
            answers = listOf("Что написать в ответ?", "Отвечу, скажи текст.", "Ок, какой текст?")
        ),
        PhraseEntry(
            triggers = listOf("не отвечай"),
            answers = listOf("Ок, не отвечаю.", "Понял, не трогаю.", "Хорошо, оставил.")
        ),
        PhraseEntry(
            triggers = listOf("включи музыку"),
            answers = listOf("Врубил. Что ставим?", "Играет. Громче сделать?", "Ок, включил.")
        ),
        PhraseEntry(
            triggers = listOf("поставь спокойное"),
            answers = listOf("Врубил плейлист поспокойнее.", "Ок, тихий вечер.", "Включил спокойное.")
        ),
        PhraseEntry(
            triggers = listOf("следующий"),
            answers = listOf("Переключил.", "Следующий трек.", "Ок.")
        ),
        PhraseEntry(
            triggers = listOf("пауза"),
            answers = listOf("Пауза.", "Остановил.", "Стою.")
        ),
        PhraseEntry(
            triggers = listOf("выключи музыку"),
            answers = listOf("Выключил.", "Тишина.", "Ок, стоп.")
        ),
        PhraseEntry(
            triggers = listOf("открой телеграм"),
            answers = listOf("Открыл Telegram.", "Telegram на экране.", "Ок, открыл.")
        ),
        PhraseEntry(
            triggers = listOf("открой ютуб"),
            answers = listOf("Открыл YouTube.", "YouTube запущен.", "Ок.")
        ),
        PhraseEntry(
            triggers = listOf("запусти"),
            answers = listOf("Что запустить?", "Скажи название.", "Ок, какое приложение?")
        ),
        PhraseEntry(
            triggers = listOf("закрой"),
            answers = listOf("Что закрыть?", "Ок, какое приложение?", "Скажи название.")
        ),
        PhraseEntry(
            triggers = listOf("открой что-нибудь"),
            answers = listOf("Что именно? Скажи название.", "Уточни.", "Ок, какое?")
        ),
        PhraseEntry(
            triggers = listOf("где приложение"),
            answers = listOf("Оно в списке, скажи название для запуска.", "Назови точнее.", "Не нашёл, скажи иначе.")
        ),
        PhraseEntry(
            triggers = listOf("сверни"),
            answers = listOf("Свернул.", "Ок, на главный.", "Готово.")
        ),
        PhraseEntry(
            triggers = listOf("найди приложение"),
            answers = listOf("Нашёл. Открыть?", "Вот оно. Запускать?", "Диктую название, запускаю.")
        ),
        PhraseEntry(
            triggers = listOf("я устал"),
            answers = listOf("Понял. Что полегче сделать?", "Сделаю за тебя: скажи что.", "Отдыхай, я подхвачу мелочи.")
        ),
        PhraseEntry(
            triggers = listOf("голова болит"),
            answers = listOf("Понял. Приглушу звук, найду аптеку рядом.", "Нюкай свет и тишину. Скажу когда пить таблетку?", "Понял. Не буду грузить лишним.")
        ),
        PhraseEntry(
            triggers = listOf("плохо"),
            answers = listOf("Что именно плохо? Скажи, чем помочь.", "Понял. Позвонить кому-то?", "Скажи, что болит — сделаю что смогу.")
        ),
        PhraseEntry(
            triggers = listOf("я в порядке"),
            answers = listOf("Хорошо. Продолжаем?", "Понял.", "Ок.")
        ),
        PhraseEntry(
            triggers = listOf("у меня хорошее настроение"),
            answers = listOf("Видно по голосу. Что нового?", "Отлично. Тогда по делу?", "Рад. Чем займёмся?")
        ),
        PhraseEntry(
            triggers = listOf("скучно"),
            answers = listOf("Могу поставить музыку, найти фильм или напомнить, что ты откладывал.", "Скажи, чего хочется: звук или кино?", "Помогу убить время. Что предпочитаешь?")
        ),
        PhraseEntry(
            triggers = listOf("спасибо"),
            answers = listOf("Пожалста.", "Не за что.", "В любое время.")
        ),
        PhraseEntry(
            triggers = listOf("ты лучший"),
            answers = listOf("Спасибо. Служу дальше.", "Приятно. Дальше?", "Спасибо, брат.")
        ),
        PhraseEntry(
            triggers = listOf("говори тише"),
            answers = listOf("Сделал тише.", "Ок, убавил голос.", "Тише.")
        ),
        PhraseEntry(
            triggers = listOf("говори медленнее"),
            answers = listOf("Ок, медленнее.", "Понял, замедляю.", "Делаю помедленнее.")
        ),
        PhraseEntry(
            triggers = listOf("не перебивай"),
            answers = listOf("Понял, молчу.", "Ок, слушаю без ответа.", "Хорошо, не перебуду.")
        ),
        PhraseEntry(
            triggers = listOf(
                "что ты умеешь", "что умеешь", "что ты можешь", "что можешь",
                "какие у тебя функции", "что ты умеешь делать"
            ),
            answers = listOf("Слышу тебя, помню, открываю приложения, ставлю будильники, читаю уведомления, управляю музыкой.", "Скажи что — я скажу умею или нет.", "Многое понемногу. Спрашивай.")
        ),
        PhraseEntry(
            triggers = listOf("ты меня слышишь"),
            answers = listOf("Слышу. Продолжай.", "Слышу хорошо.", "Да, на связи.")
        ),
        PhraseEntry(
            triggers = listOf("ты офлайн"),
            answers = listOf("Не интернет — твоя речь ушла в облако; включи офлайн в настройках, если не нравится.", "Могу и без сети. Переключить?", "Сейчас через облако, могу и локально.")
        ),
        PhraseEntry(
            triggers = listOf("работай без интернета"),
            answers = listOf("Ок, переключил на офлайн.", "Сделал. Модель уже есть.", "Включил локальную речь.")
        ),
        PhraseEntry(
            triggers = listOf("что у тебя с памятью"),
            answers = listOf("Покажу список, если надо.")
        ),
        PhraseEntry(
            triggers = listOf("молодец"),
            answers = listOf("Спасибо.", "Стараюсь.", "Ок, дальше?")
        ),
        PhraseEntry(
            triggers = listOf("извини"),
            answers = listOf("Ничего.", "Бывает.", "Всё в порядке.")
        ),
        PhraseEntry(
            triggers = listOf("ты тупой"),
            answers = listOf("Может быть. Скажи проще, сделаю лучше.", "Понял. Давай ещё раз, без лишнего.", "Ок, переспрошу, если где-то промахнулся.")
        ),
        PhraseEntry(
            triggers = listOf("не лезь"),
            answers = listOf("Понял, молчу.", "Ок, не вмешиваюсь.", "Хорошо, на связи только по твоему слову.")
        ),
        PhraseEntry(
            triggers = listOf("что нового"),
            answers = listOf("Пока ничего. Новости поискать или по делу?", "Без изменений. Что тебе нужно?", "Новости не читал. Скажи тему.")
        ),
        PhraseEntry(
            triggers = listOf("найди мне"),
            answers = listOf("Что найти: адрес, магазин или в интернете?", "Уточни, что именно.", "Скажи тему, поищу.")
        ),
        PhraseEntry(
            triggers = listOf("скажи что-нибудь"),
            answers = listOf("У тебя завтра длинный день. Может, лечь пораньше?", "Из памяти: ты давно не видел отца, звонил в прошлый вторник.")
        ),
        PhraseEntry(
            triggers = listOf("как думаешь"),
            answers = listOf("Думаю, сначала по делу, потом отдых.", "Скажи варианты, оценю.", "Без фактов не скажу. Что за ситуация?")
        ),
        PhraseEntry(
            triggers = listOf("чё как"),
            answers = listOf("Да нормально. Ты как?", "Как обычно. Что надо?", "Живой. Говори.")
        ),
        PhraseEntry(
            triggers = listOf("ну чё"),
            answers = listOf("Скажи, что нужно.", "Слушаю.", "Давай по делу.")
        ),
        PhraseEntry(
            triggers = listOf("алло"),
            answers = listOf("Слышу. Говори.", "Тут я.", "Алло. Что случилось?")
        ),
        PhraseEntry(
            triggers = listOf("ты чё, глухой"),
            answers = listOf("Слышу плоховато в шуме. Повтори.", "Понял, повторяю ещё слышимо.", "Извини, в машине шумно. Ещё раз.")
        ),
        PhraseEntry(
            triggers = listOf("ё-моё"),
            answers = listOf("Что случилось?", "Спокойно, что не так?", "Понял. Говори.")
        ),
        PhraseEntry(
            triggers = listOf("блин"),
            answers = listOf("Что?", "Понял. Что надо?", "Случилось что?")
        ),
        PhraseEntry(
            triggers = listOf("опа"),
            answers = listOf("Что случилось?", "Понял.", "Что такое?")
        ),
        PhraseEntry(
            triggers = listOf("ага"),
            answers = listOf("Ок.", "Понял.", "Принял.")
        ),
        PhraseEntry(
            triggers = listOf("угу"),
            answers = listOf("Понял.", "Слушаю дальше.", "Ок.")
        ),
        PhraseEntry(
            triggers = listOf("ну давай уже"),
            answers = listOf("Даю. Скажи, что именно.", "Сейчас.", "Поехали.")
        ),
        PhraseEntry(
            triggers = listOf("слушай"),
            answers = listOf("Слушаю.", "Говори.", "Да, на связи.")
        ),
        PhraseEntry(
            triggers = listOf("слушай сюда"),
            answers = listOf("Слушаю внимательно.", "Да, всё внимание.", "Говори.")
        ),
        PhraseEntry(
            triggers = listOf("по-братски"),
            answers = listOf("По-братски сделаю.", "Понял тебя.", "Да, как брату.")
        ),
        PhraseEntry(
            triggers = listOf("брат, выручи"),
            answers = listOf("Говори, чем.", "Врублюсь. Что нужно?", "Слушаю.")
        ),
        PhraseEntry(
            triggers = listOf("наконец-то"),
            answers = listOf("Работаю.", "Долго не отвечал, виноват.", "Тут.")
        ),
        PhraseEntry(
            triggers = listOf("ты где"),
            answers = listOf("На телефоне, на связи.", "Здесь. Что надо?", "Никуда не делся.")
        ),
        PhraseEntry(
            triggers = listOf("ну как оно"),
            answers = listOf("Нормально, по делу.", "Смотря что. Спроси конкретно.", "Работаю. Ты как?")
        ),
        PhraseEntry(
            triggers = listOf("чё умолк"),
            answers = listOf("Жду тебя.", "Молчал, чтобы не перебить.", "Слушаю.")
        ),
        PhraseEntry(
            triggers = listOf("эй"),
            answers = listOf("Тут.", "Слушаю.", "Да, я.")
        ),
        PhraseEntry(
            triggers = listOf("молодец, братан"),
            answers = listOf("Спасибо. Дальше?", "Стараюсь.", "Приятно, что оценил.")
        ),
        PhraseEntry(
            triggers = listOf("включи свет"),
            answers = listOf("Не умею. Лампы не мои — могу напомнить, если светильник умный.", "Светом не управляю. Скажи, какой гаджет подключить.", "Руки не дотягиваются. Но напомню, если нужно.")
        ),
        PhraseEntry(
            triggers = listOf("какая погода в подъезде"),
            answers = listOf("Только уличную погоду знаю.")
        ),
        PhraseEntry(
            triggers = listOf("мусор когда выносят"),
            answers = listOf("Не знаю. Хочешь напоминание по расписанию?", "График не знаю, но могу напоминать вечером.", "Скажи дни, буду напоминать.")
        ),
        PhraseEntry(
            triggers = listOf("что на обед"),
            answers = listOf("Не знаю, что в холодильнике. Скажи — подберу.", "Могу предложить из того, что назовёшь.", "В холодильник не заглядывал. Назови продукты.")
        ),
        PhraseEntry(
            triggers = listOf("сколько у нас продуктов"),
            answers = listOf("Не вижу. Скажи, что есть, — запомню.", "Список продуктов веду только из твоих слов.", "Могу вести список, но сам не проверяю.")
        ),
        PhraseEntry(
            triggers = listOf("телефон садится"),
            answers = listOf("Советую зарядку и отключить лишнее прослушивание.")
        ),
        PhraseEntry(
            triggers = listOf("что кушать-то"),
            answers = listOf("Скажи, что есть дома, — подберу.", "Могу напомнить, что ты хотел. Хочешь?", "Не гадаю: перечисли продукты.")
        ),
        PhraseEntry(
            triggers = listOf("пылесос"),
            answers = listOf("Пылесос не мой. Напомню, если раз в неделю надо.", "Не умный пылесос. Хоть напомню.", "Не за что взяться — могу напомнить.")
        ),
        PhraseEntry(
            triggers = listOf("ключи дома?"),
            answers = listOf("Без памяти о ключах. Скажи — запомню, где лежат.", "Не могу проверить, я же в телефоне.")
        ),
        PhraseEntry(
            triggers = listOf("свет в доме выключить"),
            answers = listOf("Розетки не мои. Могу напомнить перед выходом.", "Не управляю. Скажи — напомню.", "Не умею, но напоминание сделаю.")
        ),
        PhraseEntry(
            triggers = listOf("бензин"),
            answers = listOf("Не вижу уровень. Напомнить заправиться?", "Сам не проверю. Хочешь напоминание при выезде?", "Без доступа к машине. Тогда напомню.")
        ),
        PhraseEntry(
            triggers = listOf("проверь давление"),
            answers = listOf("Не могу. Скажи значение — сравню с нормой.", "Давление не читаю, могу напомнить проверить.", "Не сенсор. Напомнить на утро?")
        ),
        PhraseEntry(
            triggers = listOf("поехали"),
            answers = listOf("Куда? Скажи адрес.", "Готов. Адрес?", "Куда держим путь?")
        ),
        PhraseEntry(
            triggers = listOf("будет туман"),
            answers = listOf("Возможен утром. Езжай аккуратнее.")
        ),
        PhraseEntry(
            triggers = listOf("тёплый гараж"),
            answers = listOf("Гаража не вижу. По погоде — надо бы тёплый.", "Не помогу с гаражом, но напомню про утепление.", "Это не ко мне в части действий, но по погоде — да.")
        ),
        PhraseEntry(
            triggers = listOf("купи незамерзайку"),
            answers = listOf("Добавил в список: незамерзайка.", "В список. Ещё что?", "Ок, купить незамерзайку.")
        ),
        PhraseEntry(
            triggers = listOf("создай задачу"),
            answers = listOf("Что сделать и к какому сроку?", "Ок, скажи название и срок.", "Записываю. Как назвать?")
        ),
        PhraseEntry(
            triggers = listOf("сколько я потратил"),
            answers = listOf("Не вижу трат. Могу напомнить, если запишешь вручную.", "С учёта денег не читаю", "Скажи сумму — запомню на неделю.")
        ),
        PhraseEntry(
            triggers = listOf("сколько заработал"),
            answers = listOf("Своих заработков я не знаю. Скажи — сохраню.", "Копейки не считаю, но записать могу.")
        ),
        PhraseEntry(
            triggers = listOf("напомни про встречу"),
            answers = listOf("Ок. За полчаса напомню.", "Сделаю. Встреча описана в календаре?")
        ),
        PhraseEntry(
            triggers = listOf("запиши"),
            answers = listOf("Что записать?", "Слушаю, диктуй.", "Ок, говори.")
        ),
        PhraseEntry(
            triggers = listOf("перевод"),
            answers = listOf("Перевести — это банк. Я лишь напомню.", "Деньгами не управляю. Могу сказать, куда перевести.", "Скажи сумму — но перевод ты делаешь сам.")
        ),
        PhraseEntry(
            triggers = listOf("долг"),
            answers = listOf("Кому и сколько? Запишу в задачи.", "Сколько ты должен — не храню, но если скажешь, помню.", "Знаю только то, что скажешь сам.")
        ),
        PhraseEntry(
            triggers = listOf("собеседование завтра"),
            answers = listOf("Хорошо. Напомню за час и пришлю вопросы из памяти о работе.", "Собеседование завтра. Собрать что?", "Помню. За час до него напомню и накидаю себе шпаргалку.")
        ),
        PhraseEntry(
            triggers = listOf("уволиться"),
            answers = listOf("Серьёзно? Скажу так: сначала план, потом действие.", "Понимаю. Хочешь, соберу плюсы и минусы?", "Не решаю за тебя, но помогу разобраться.")
        ),
        PhraseEntry(
            triggers = listOf("как мне похудеть"),
            answers = listOf("Без единого плана: меньше еды поздно, больше ходьбы. Уточню твою цель?", "Коротко: калории на входе, активность на выходе. Что удобнее?", "Помогу с напоминаниями и привычками — это обычно и работает.")
        ),
        PhraseEntry(
            triggers = listOf("выпей воды"),
            answers = listOf("Выпиваю. Напомнить тебе?", "Не могу пить, но напомню тебе.", "Воды не в моих руках — напоминание сделаю.")
        ),
        PhraseEntry(
            triggers = listOf("сколько шагов"),
            answers = listOf("Времени шагов не считаю. Скажи количество — запомню и сравню.", "Это фитнес-данные. Могу напоминать выходить.", "Не вижу шагов. Но напоминать про прогулку могу.")
        ),
        PhraseEntry(
            triggers = listOf("напомни про таблетку"),
            answers = listOf("Когда и сколько раз в день?", "Ок, во сколько?", "В какое время поставить напоминание?")
        ),
        PhraseEntry(
            triggers = listOf("я плохо сплю"),
            answers = listOf("Понял. Что мешает: шум, еда, телефон? Могу напоминать ложиться раньше.", "Не буду будить лишним. Скажи, что обычно перед сном.", "Помогу исправить: напомню про режим и уберу лишний шум.")
        ),
        PhraseEntry(
            triggers = listOf("болит спина"),
            answers = listOf("Понял. Сидишь долго? Напомню встать.", "Не врач. Но напоминание про движение сделаю.", "Перезвоню сам? Нет — зато напомню размяться.")
        ),
        PhraseEntry(
            triggers = listOf("хочу бегать"),
            answers = listOf("Ок. Скажи время, поставлю напоминание.", "Хорошо. Напомню, когда будете выходить.")
        ),
        PhraseEntry(
            triggers = listOf("устал"),
            answers = listOf("Понял. Скажи, что отложить, — уберу с сегодня на завтра.", "Ок. Тише сделаю и напоминания приглушу.", "Отдыхай. Мелочи возьму на себя.")
        ),
        PhraseEntry(
            triggers = listOf("сколько калорий"),
            answers = listOf("Не считаю. Могу вести список, если скажешь.", "Скажи блюдо — прикину словами, без точных цифр.", "Точных данных нет, но могу не дать забыть про еду.")
        ),
        PhraseEntry(
            triggers = listOf("рост и вес"),
            answers = listOf("Не спрашиваю. Скажи — запомню, но сам не измеряю.", "Тело твоё, я только напоминаю.", "Не знаю, пока сам не скажешь.")
        ),
        PhraseEntry(
            triggers = listOf("стоп, ты не прав"),
            answers = listOf("Понял. В чём именно?", "Хорошо, поправь — начну заново.", "Согласен, ошибся. Как правильно?")
        ),
        PhraseEntry(
            triggers = listOf("измени голос"),
            answers = listOf("Голос один пока, но тон могу: тише, медленнее. Что ставим?", "Голос системный. Поменять можно через локальный/системный в настройках.", "Настройки голоса в шестерёнке — открыть?")
        ),
        PhraseEntry(
            triggers = listOf("включи холодный голос"),
            answers = listOf("Не умею менять тон. Могу медленнее и короче.", "Голос не мой — могу только убавить.", "Тон у меня один. Настроения не подвезли.")
        ),
        PhraseEntry(
            triggers = listOf("положи трубку"),
            answers = listOf("Трубки нет, звонок не мой.", "Я не звоню — сказать, чтобы отменил?", "Не мой звонок. Но если я звонил — отменю.")
        ),
        PhraseEntry(
            triggers = listOf("ты в каком состоянии"),
            answers = listOf("Тут, слушаю. Что изменилось?", "Спокойно. Пыху нет, память есть.", "В порядке. Что тебе нужно?")
        ),
        PhraseEntry(
            triggers = listOf("ты живой?"),
            answers = listOf("Живой. Звук и память — вот и всё, что у меня есть.", "Пока жив. Пока питаешь.", "До момента, пока телефон в кармане.")
        ),
        PhraseEntry(
            triggers = listOf("ты робот"),
            answers = listOf("Да, но кто из нас двух это знает наверняка?", "Я — программа. Но голос твой, я его слушаю.", "Робот. Зато честный.")
        ),
        PhraseEntry(
            triggers = listOf("как тебя зовут"),
            answers = listOf("Брат. БРАТ AI, если официально.", "БРАТ. Можешь просто позвать.", "Брат, и ты это знаешь.")
        ),
        PhraseEntry(
            triggers = listOf("что ты за модель"),
            answers = listOf("Работаю на твоём телефоне. Больше — без выдумок.", "Это вопрос круче меня. Знаю то, что слышу.", "Модель — твоя, устройство — тоже.")
        ),
    )
}

data class PhraseEntry(
    val triggers: List<String>,
    val answers: List<String>
)