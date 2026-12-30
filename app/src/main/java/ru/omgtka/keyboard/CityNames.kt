package ru.omgtka.keyboard

/** Exact Russian place names. This is a casing rule, never a spelling correction. */
internal object CityNames {
    private enum class Context { ANY, PLACE, TRAVEL }

    // Generate only the cases of listed names. Stripping arbitrary endings from
    // input would also turn unrelated everyday words into proper names.
    private enum class Form(val drop: Int, vararg val endings: String) {
        FIXED(0),
        HARD(0, "а", "у", "ом", "е"),
        SIBILANT(0, "а", "у", "ем", "е"),
        SOFT(1, "я", "ю", "ем", "е"),
        A(1, "ы", "е", "у", "ой", "ою"),
        KA(1, "и", "е", "у", "ой", "ою"),
        YA(1, "и", "е", "ю", "ей", "ею"),
        IYA(1, "и", "ю", "ей", "ею"),
        FEMININE(1, "и", "ью"),
        NEUTER(1, "а", "у", "ом", "е")
    }

    private val cities = buildMap<String, Context>(1024) {
        fun add(name: String, context: Context) {
            put(name, context)
            if ('ё' in name) put(name.replace('ё', 'е'), context)
            if ('-' in name) put(name.replace('-', ' '), context)
        }

        fun register(names: String, form: Form = Form.FIXED, context: Context = Context.ANY, tail: String = "") {
            for (name in names.split(' ')) {
                val base = name.dropLast(form.drop)
                add(name + tail, context)
                for (ending in form.endings) add(base + ending + tail, context)
            }
        }

        // Russia. The instrumental of a place such as Ростов is Ростовом.
        register("москва самара уфа тула пенза кострома вологда анапа махачкала элиста ялта", Form.A)
        register("балашиха калуга", Form.KA)
        register("тверь пермь казань рязань астрахань тюмень", Form.FEMININE)
        register("ярославль ставрополь севастополь симферополь анадырь суздаль", Form.SOFT)
        register("петербург санкт-петербург питер новосибирск екатеринбург челябинск омск", Form.HARD)
        register("новгород красноярск ростов краснодар волгоград саратов иркутск хабаровск", Form.HARD)
        register("владивосток барнаул ижевск ульяновск оренбург новокузнецк томск курск", Form.HARD)
        register("киров калининград новороссийск белгород брянск мурманск таганрог", Form.HARD)
        register("архангельск смоленск якутск саранск сургут псков петрозаводск", Form.HARD)
        register("тамбов магнитогорск дзержинск сыктывкар благовещенск пятигорск", Form.HARD)
        register("кисловодск геленджик красногорск подольск реутов серпухов", Form.HARD)
        register("нальчик владикавказ черкесск магадан майкоп норильск абакан", Form.HARD)
        register("нижневартовск нефтеюганск нефтекамск нижнекамск салехард", Form.HARD)
        register("сызрань назрань", Form.FEMININE)
        register("новокуйбышевск волгодонск новочеркасск стерлитамак орск каспийск дербент", Form.HARD)
        register("воронеж", Form.SIBILANT)
        register("иваново кемерово одинцово домодедово орехово-зуево", Form.NEUTER)
        register("сочи тольятти улан-удэ туапсе ессентуки ессентуков ессентукам ессентуками ессентуках")
        register("чебоксары чебоксар чебоксарам чебоксарами чебоксарах")
        register("мытищи мытищ мытищам мытищами мытищах химки химок химкам химками химках")
        register("йошкар-ола", Form.A)
        register("ростов", Form.HARD, tail = "-на-дону")
        register("комсомольск", Form.HARD, tail = "-на-амуре")
        register("ханты-мансийск южно-сахалинск горно-алтайск", Form.HARD)

        // Other frequent destinations in Russian-language messages.
        register("минск могилёв витебск улан-батор", Form.HARD)
        register("брест бобруйск киев донецк харьков днепр луганск", Form.HARD)
        register("кишинёв ереван ташкент самарканд бишкек шымкент усть-каменогорск", Form.HARD)
        register("алматы тбилиси батуми душанбе гродно")
        register("баку", context = Context.PLACE)
        register("гомель", Form.SOFT)
        register("астана караганда одесса варшава барселона анкара доха", Form.A)
        register("прага рига", Form.KA)
        register("вильнюс таллин таллинн берлин лондон мадрид рим милан", Form.HARD)
        register("амстердам стокгольм копенгаген дублин лиссабон франкфурт", Form.HARD)
        register("мюнхен будапешт белград бухарест стамбул цюрих гамбург краков", Form.HARD)
        register("париж", Form.SIBILANT)
        register("брюссель дубай шанхай монреаль сидней", Form.SOFT)
        register("франкфурт", Form.HARD, tail = "-на-майне")
        register("анталья", Form.YA)
        register("анталия валенсия софия", Form.IYA)
        register("пекин сеул бангкок пхукет сингапур гонконг каир иерусалим тель-авив", Form.HARD)
        register("нью-йорк лос-анджелес вашингтон бостон", Form.HARD)
        register("токио мумбаи абу-даби осло хельсинки торонто чикаго")
        register("майами сан-франциско рио-де-жанейро")

        // Whole phrases only. Never capitalize standalone adjectives such as
        // «нижний» or «новый» in anticipation of a possible next word.
        fun phrases(vararg forms: String, context: Context = Context.ANY) {
            for (phrase in forms) add(phrase, context)
        }
        phrases("нижний новгород", "нижнего новгорода", "нижнему новгороду", "нижним новгородом", "нижнем новгороде")
        phrases("нижний тагил", "нижнего тагила", "нижнему тагилу", "нижним тагилом", "нижнем тагиле")
        phrases("великий новгород", "великого новгорода", "великому новгороду", "великим новгородом", "великом новгороде")
        phrases("великий устюг", "великого устюга", "великому устюгу", "великим устюгом", "великом устюге")
        phrases("новый уренгой", "нового уренгоя", "новому уренгою", "новым уренгоем", "новом уренгое")
        phrases("старый оскол", "старого оскола", "старому осколу", "старым осколом", "старом осколе")
        phrases("ростов великий", "ростова великого", "ростову великому", "ростовом великим", "ростове великом")
        phrases("сергиев посад", "сергиева посада", "сергиеву посаду", "сергиевым посадом", "сергиевом посаде")
        phrases("набережные челны", "набережных челнов", "набережным челнам", "набережными челнами", "набережных челнах")
        phrases("минеральные воды", "минеральных вод", "минеральным водам", "минеральными водами",
            "минеральных водах", context = Context.TRAVEL)
        phrases("петропавловск-камчатский", "петропавловска-камчатского", "петропавловску-камчатскому",
            "петропавловском-камчатским", "петропавловске-камчатском")

        // Ambiguous names need a location marker. Especially common nouns
        // such as «шахты» need a city label or an actual travel expression.
        register("братск пушкин владимир королёв львов", Form.HARD, Context.PLACE)
        register("чита", Form.A, Context.PLACE)
        register("грозный грозного грозному грозным грозном", context = Context.TRAVEL)
        register("орёл орла орле орлу орлом", context = Context.PLACE)
        register("дели", context = Context.PLACE)
        register("курган клин", Form.HARD, Context.TRAVEL)
        register("находка", Form.KA, Context.TRAVEL)
        register("шахты шахт шахтам шахтами шахтах", context = Context.TRAVEL)
        register("вена", Form.A, Context.TRAVEL)
    }

    private val labels = setOf("город", "города", "городу", "городе", "городом")
    private val location = setOf("в", "во", "из", "до", "под", "около", "возле", "близ", "через", "по", "мимо")
    // «Из Львова» and «из Королёва» take the genitive. The uninflected
    // spellings after «из» can be plurals of ordinary nouns instead.
    private val pluralHomonyms = setOf("львов", "королев", "королёв")
    private val accusative = setOf("в", "во", "через", "под")
    private val madeFrom = setOf("сделан", "сделана", "сделано", "сделаны",
        "изготовлен", "изготовлена", "изготовлено", "изготовлены", "состоит", "состоят")
    private val travel = setOf("еду", "едем", "езжу", "поеду", "поедем", "приехал", "приехала", "приехали",
        "лечу", "летим", "прилетел", "прилетела", "прилетели", "живу", "живём", "живем", "родом",
        "прилетаю", "прилетаем", "прилечу", "прилетим", "улетаю", "улетаем", "улечу", "улетим",
        "приезжаю", "приезжаем", "приеду", "приедем", "прибываю", "прибываем",
        "билет", "билеты", "рейс", "поезд", "переехал", "переехала", "переехали",
        "были", "был", "была", "отдыхаем", "нахожусь", "родился", "родилась",
        "вернулся", "вернулась", "вернулись", "возвращаюсь", "возвращаемся",
        "вылет", "вылетаю", "вылетаем", "пересадка", "гостиница", "отель", "поездка", "экскурсия")

    fun replacement(lower: String, before: String): String? {
        val context = cities[lower] ?: return null
        if (context != Context.ANY) {
            val previous = TextUnits.plainWordsBefore(before, 2)
            val last = previous.lastOrNull()
            val label = last in labels || before.trimEnd(' ', '\u00a0').let {
                it.endsWith("г.", ignoreCase = true) && (it.length == 2 || it[it.length - 3].isWhitespace())
            }
            if (!label) {
                if (last !in location) return null
                val cue = previous.getOrNull(previous.lastIndex - 1)
                if (last == "из" && cue in madeFrom) return null
                if (lower in pluralHomonyms && last !in accusative) return null
                if (context == Context.TRAVEL && cue !in travel) return null
            }
        }
        return buildString(lower.length) {
            var start = 0
            for (i in 0..lower.length) {
                if (i < lower.length && lower[i] != '-' && lower[i] != ' ') continue
                val word = lower.substring(start, i)
                append(if (word == "на" || word == "де") word else word.replaceFirstChar { it.uppercaseChar() })
                if (i < lower.length) append(lower[i])
                start = i + 1
            }
        }
    }
}
