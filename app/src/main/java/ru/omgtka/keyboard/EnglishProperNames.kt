package ru.omgtka.keyboard

import java.util.Locale

/** Exact spellings only. The caller checks editor policy and both phrase boundaries. */
internal object EnglishProperNames {
    private fun names(vararg values: String) = values.associateBy { it.lowercase(Locale.ROOT) }

    private val familiar = names(
        "Adam", "Alex", "Alexander", "Alexandra", "Alice", "Andrew", "Anna", "Anthony",
        "Benjamin", "Charlotte", "Charles", "Chris", "Christopher", "Daniel", "David",
        "Elizabeth", "Ella", "Emily", "Emma", "Ethan", "George", "Hannah", "Henry",
        "Isabella", "Jacob", "James", "Jennifer", "Jessica", "John", "Joseph", "Julia",
        "Kate", "Liam", "Lucas", "Maria", "Mary", "Matthew", "Michael", "Natalie",
        "Nicholas", "Noah", "Olivia", "Rachel", "Robert", "Ryan", "Sarah", "Sophia",
        "Thomas", "Victoria", "William", "Anastasia", "Andrey", "Danil", "Dmitry",
        "Elena", "Igor", "Ivan", "Nikita", "Olga", "Pavel", "Sergey", "Tatiana",
        "Anna-Maria", "Anne-Marie", "Jean-Luc", "Jean-Pierre", "Mary-Jane",

        "Amsterdam", "Athens", "Bangkok", "Barcelona", "Beijing", "Berlin", "Boston",
        "Brussels", "Budapest", "Cairo", "Chicago", "Delhi", "Dubai", "Dublin",
        "Helsinki", "Istanbul", "Kazan", "Lisbon", "London", "Madrid", "Melbourne",
        "Moscow", "Mumbai", "Munich", "Oslo", "Paris", "Prague", "Rome", "Seoul",
        "Shanghai", "Singapore", "Sochi", "Stockholm", "Sydney", "Tokyo", "Toronto",
        "Vancouver", "Vienna", "Warsaw", "Washington", "Zurich",
        "Cape Town", "Hong Kong", "Las Vegas", "Los Angeles", "Mexico City", "New Delhi",
        "New York", "New York City", "Rio de Janeiro", "Saint Petersburg", "St Petersburg",
        "San Diego", "San Francisco", "San Jose", "Tel Aviv", "Aix-en-Provence",
        "Baden-Baden", "Rostov-on-Don", "Stratford-upon-Avon"
    )

    private val ambiguous = names(
        "April", "Austin", "Bill", "Bob", "Grace", "Jack", "Mark", "Max",
        "May", "Peter", "Rose", "Will"
    )
    private val introductions = arrayOf(
        "my name is ", "my first name is ", "his name is ", "her name is ",
        "their name is ", "your name is ", "you can call me "
    )
    private val travel = arrayOf("flight to ", "flight from ", "trip to ", "flying to ", "train to ")

    private fun follows(before: String, phrases: Array<String>): Boolean = phrases.any { phrase ->
        val start = before.length - phrase.length
        (start == 0 || start > 0 && before[start - 1].isWhitespace()) &&
            before.endsWith(phrase, ignoreCase = true)
    }

    fun replacement(lower: String, before: String): String? {
        familiar[lower]?.let { return it }
        val name = ambiguous[lower] ?: return null
        return name.takeIf {
            follows(before, introductions) || lower == "austin" && follows(before, travel)
        }
    }
}
