package ru.omgtka.keyboard

/**
 * A closed set of given names. Endings are expanded once, never applied
 * to arbitrary input. The original spelling (including ё) stays with the caller.
 */
internal object PersonNames {
    private val forms = buildSet {
        fun group(names: String, cut: Int, endings: String) {
            val suffixes = endings.split(' ')
            for (name in names.split(' ')) {
                add(name)
                val stem = name.dropLast(cut)
                for (suffix in suffixes) add(stem + suffix)
            }
        }
        group("александр альберт амир антон арсен артем артур архип ахмед " +
            "богдан борис вадим валентин вениамин виктор влад владимир владислав всеволод вячеслав " +
            "глеб герман давид данил даниил демид демьян денис егор ефим захар иван ильдар кирилл " +
            "клим константин леон леонид макар максим марат марк мирон мирослав михаил назар олег оскар " +
            "петр платон прохор роберт родион роман руслан рустам серафим " +
            "святослав семен станислав степан тарас тимур федор филипп эдуард эльдар ярослав " +
            "алик владик гарик димон жорик макс павлик стас",
            0, "а у ом е")
        group("алексей андрей гордей елисей матвей николай сергей тимофей " +
            "даниэль игорь камиль лазарь рамиль рафаэль", 1, "я ю ем е")
        group("анатолий аркадий арсений артемий валерий василий виталий геннадий георгий " +
            "григорий дмитрий евгений иннокентий савелий сергий юрий", 1, "я ю ем и")
        group("александра алена алина алиса алла амина ангелина анжела анна антонина арина " +
            "белла валентина варвара василиса вера влада галина дарина диана ева екатерина " +
            "елена елизавета жанна зинаида инна ирина карина катерина кира кристина лариса " +
            "людмила маргарита марина марьяна милана милена мирослава надежда нина оксана полина " +
            "регина римма светлана серафима снежана тамара татьяна ульяна элина эльвира эмма юлиана яна ярослава " +
            "вова валера гена данила дима жора зина ира лена лера лиза " +
            "люба люда мила никита рита рома света слава степа тема тома юра", 1, "ы е у ой ою")
        group("анжелика вероника вика ника ольга серега сережка " +
            "антошка бориска вовка димка ленка лешка пашка санька сашка", 1, "и е у ой ою")
        group("алеша гриша даша ксюша леша маша миша наташа паша саша сережа танюша тимоша",
            1, "и е у ей ею")
        group("анастасья дарья зоя майя марья наталья олеся софья " +
            "аня боря валя ваня варя вася витя володя галя даня женя катя коля костя " +
            "леня митя надя настя оля петя поля саня соня таня толя юля",
            1, "и е ю ей ею")
        group("амелия анастасия валерия виктория дария евгения ксения лилия мария наталия " +
            "софия таисия эмилия юлия", 1, "и ю ей ею")
        addAll(listOf("павел", "павла", "павлу", "павлом", "павле",
            "лев", "льва", "льву", "львом", "льве",
            "илья", "ильи", "илье", "илью", "ильей", "ильею",
            "любовь", "любови", "любовью", "алсу"))
    }

    // These are also nouns, imperatives or ordinary verb forms. The API
    // sees only the left context, so prefer a missed capital to a false edit.
    private val address = setOf("вера", "любовь", "надежда", "роман", "слава", "света",
        "лев", "сережка", "соня", "поля", "ника", "люба", "тома", "мила", "семен", "лилия",
        "гена", "тема", "жора", "майя")
    private val verbForms = setOf("машу", "колю", "валю", "варю", "пашу", "женю", "борю")
    private val objectForms = setOf("веру", "надежду",
        "славу", "свету", "любовь", "романа", "льва", "сережку", "соню", "полю", "семена",
        "марка", "лилию", "гену", "нику") + verbForms
    private val fromForms = setOf("маши", "кати", "коли", "вали", "жени", "вари", "юли", "паши",
        "сони", "светы", "вики", "бори", "пети", "толи", "поли", "вити", "дани")
    private val toForms = setOf("коле", "роману", "вере", "надежде", "славе", "свете",
        "льву", "сережке", "соне", "семену", "лилии", "гене", "марку", "нике", "миле", "оле", "алле")
    private val withForms = setOf("романом", "верой", "надеждой", "славой", "светой",
        "львом", "сережкой", "соней", "полей", "семеном", "лилией", "костей", "саней", "колей", "макаром")
    private val literal = setOf("жене", "любой", "любою", "любы", "любовью", "романе",
        "семене", "льве", "верою", "надеждою", "славою", "сережки", "сережкою",
        "полею", "поле", "милы", "милой", "милою", "тому", "томе", "томы", "томой",
        "томою", "гордее", "ники", "колею", "лилиею", "марке",
        "темы", "теме", "тему", "темой", "темою")
    private val guardedGenitives = setOf("романа", "марка", "льва", "семена", "гена",
        "веры", "надежды", "славы", "кости", "гены", "лени", "сани")
    private val distinctYo = setOf("тёма", "тёмы", "тёме", "тёму", "тёмой", "тёмою",
        "семён", "семёна", "семёну", "семёном", "семёне", "лёни", "лёней")
    private val guarded = address + objectForms + fromForms + toForms + withForms + guardedGenitives
    private val introductions = setOf("зовут", "зовется", "зовётся", "имя", "подруга", "друг",
        "коллега", "брат", "сестра", "сын", "дочь", "дочка", "сосед", "соседка",
        "приятель", "приятельница", "одноклассник", "одноклассница")
    private val greetings = setOf("привет", "здравствуй", "здравствуйте", "спасибо",
        "слушай", "послушай", "извини", "простите", "прости", "поздравляю", "эй", "позвонил", "позвонила")
    // Expand only listed verbs, once. «пригласил/а/и» and
    // «познакомился/познакомилась/познакомились» give the same evidence.
    private fun pastForms(vararg masculine: String) = buildSet {
        for (verb in masculine) {
            add(verb)
            if (verb.endsWith("лся")) {
                val base = verb.dropLast(2)
                add(base + "ась")
                add(base + "ись")
            } else {
                add(verb + "а")
                add(verb + "и")
            }
        }
    }

    private val encounter = pastForms("встретил")
    private val meeting = encounter + pastForms("позвал", "пригласил", "поздравил", "спросил",
        "окликнул", "обнял", "разбудил", "поприветствовал") + setOf(
        "встреть", "встретьте", "позови", "позовите", "позвать", "позовём", "позовем",
        "пригласи", "пригласите", "пригласить", "пригласим", "поздравь", "поздравьте",
        "поздравить", "поздравим", "спроси", "спросите", "обними", "обнимите", "разбуди", "разбудите")
    private val referring = setOf("знаю", "знаешь", "видел", "видела", "видели", "люблю", "жду",
        "увидел", "увидела", "увидели", "помню", "вижу", "спросить", "попросил", "попросила", "попросили")
    // «Покажи марку» can refer to a brand. Require a clear recipient for
    // this dative, or a call such as «передай привет Марку».
    private val recipient = setOf("звоню", "позвони", "позвоню", "позвонил", "позвонила",
        "позвоните", "ответь", "помоги", "привет")
    private val message = recipient + setOf("пишу", "напишу", "написал", "написала", "напиши", "напишите",
        "передай", "передайте", "расскажи", "скажи", "скажите", "отправь", "перешли", "покажи")
    private val drinkMeasures = setOf("бутылка", "бутылку", "бутылки", "бутылок", "стакан", "стакана",
        "стаканов", "бокал", "бокала", "бокалов", "рюмка", "рюмку", "рюмки", "рюмок", "литр", "литра",
        "литров", "л", "мл", "миллилитров", "грамм", "граммов", "капля", "каплю", "капель", "глоток",
        "глотка", "глотков", "немного", "много", "мало", "побольше", "поменьше", "чуть", "сколько",
        "крепкого", "темного", "тёмного", "светлого", "белого", "кубинского", "выдержанного")

    private val visits = setOf("иду", "еду", "пойду", "поеду", "зайду", "зашел", "зашла")
    private val company = pastForms("встретился", "познакомился", "поговорил", "созвонился",
        "пообщался", "переписывался", "подружился") + setOf("мы", "переписываюсь", "переписываемся",
        "поговори", "поговорите", "поговорим", "созвонимся", "встретимся", "познакомься",
        "познакомьтесь", "знаком", "знакома", "знакомы")
    private val attribution = pastForms("спросил", "узнал", "уточнил", "остановился") + setOf(
        "спроси", "спросите", "спросить", "узнай", "узнайте", "уточни", "уточните",
        "ночую", "гостях", "гостим")
    // An ambiguous genitive after «от» needs evidence of a sender.
    private val correspondence = setOf("письмо", "письма", "записка", "записку", "записки",
        "сообщение", "сообщения", "смс", "звонок", "звонка", "звонки", "ответ", "ответа", "ответы", "привет",
        "приглашение", "приглашения", "поздравление", "поздравления", "открытка", "открытку", "открытки")
    private val conversation = setOf("разговора", "созвона", "беседы", "переписки", "знакомства")
    private val genitivePrepositions = setOf("у", "от", "для", "без", "после", "нет")
    private val closeNames = setOf("коле", "свете", "соне", "оле", "алле")
    private val yoStems = listOf("алён", "алёш", "артём", "лён", "лёш", "пётр", "серёг", "серёж", "стёп", "фёдор")

    fun matches(lower: String, before: String): Boolean {
        if (lower.length !in 3..16) return false
        if ('ё' in lower && lower in distinctYo) return true
        // ё can occur in the stem, never as an arbitrary spelling of an ending
        // (e.g. the interjection «аллё» is not the dative of «Алла»).
        if ('ё' in lower && yoStems.none { lower.startsWith(it) && 'ё' !in lower.drop(it.length) }) return false
        val word = lower.replace('ё', 'е')
        if (word !in forms || word in literal) return false
        if (word == "рома") {
            // A measure can adjoin the number (100мл) or follow a narrow space.
            val measure = before.trimEnd(' ', '\u00a0', '\u202f').takeLastWhile { it.isLetter() }
            return measure.lowercase() !in drinkMeasures
        }
        if (word !in guarded) return true
        val preceding = before.trimEnd(' ', '\u00a0')
        if (preceding.length == before.length || preceding.isEmpty()) return false
        val comma = preceding.endsWith(',')
        val separator = preceding.last() in ":—–-"
        val parts = TextUnits.plainWordsBefore(if (comma || separator) preceding.dropLast(1) + " " else before)
        val prev = parts.lastOrNull() ?: return false
        val prior = parts.getOrNull(parts.lastIndex - 1)
        if (word in address && prev in introductions) return true
        if (separator) return false
        // «Пока, Света» is an address. «Пока света нет» is not.
        if (word in address && (prev in greetings || comma && prev == "пока" || when (prior) {
                "доброе" -> prev == "утро"
                "добрый" -> prev == "день" || prev == "вечер"
                "как" -> prev == "дела"
                else -> false
            })) return true
        if (comma) return false
        if (word == "любовь" && prev in encounter) return false
        if (word in objectForms && (prev in meeting || word in verbForms && prev in referring)) return true
        if (word in fromForms && prev in genitivePrepositions) return true
        if (word in guardedGenitives) {
            if (prev == "у" && prior in attribution) return true
            if (prev == "от" && prior in correspondence) return true
        }
        if (word in toForms) {
            val signals = if (word == "марку") recipient else message
            // In «передай привет Боре и Соне» the first recipient must
            // already look like a name. Do not infer this from «и» alone.
            if (prev == "и" && prior != null && prior in forms && prior.last() in "еую" &&
                TextUnits.plainWordsBefore(before, 3).getOrNull(0) in signals) {
                val left = preceding.dropLast(1).trimEnd(' ', '\u00a0')
                if (left.getOrNull(left.length - prior.length)?.isUpperCase() == true) return true
            }
            return prev in signals || prev == "к" && (word in closeNames || prior in visits)
        }
        if (word !in withForms || prev != "с") return false
        if (prior in company) return true
        // A time reference to a conversation is stronger than «с надеждой».
        return prior in conversation && TextUnits.plainWordsBefore(before, 3).firstOrNull() == "после"
    }
}
