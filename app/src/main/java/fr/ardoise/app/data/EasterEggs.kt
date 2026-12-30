package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.MonthDay

/**
 * Hidden features and little surprises. Found eggs are remembered on the device (shared by all
 * profiles) and listed on a secret page, opened by tapping the version number 7 times.
 */
object EasterEggs {
    enum class Egg(val emoji: String, val title: String, val description: String, val hint: String) {
        VERSION("🔍", "Le curieux", "Tu as tapé 7 fois sur le numéro de version.", "Les développeurs ont une habitude avec les numéros de version…"),
        LOGO("🌀", "Tonneau !", "Le logo de l'écran de connexion a fait un tour complet.", "Le logo de connexion n'aime pas qu'on l'embête."),
        GREETING("💬", "Philosophe", "Un appui long sur le message d'accueil révèle une citation.", "L'accueil a plus de choses à dire si on insiste."),
        SHAKE("📳", "Ça secoue", "Secouer le téléphone sur l'accueil lance des confettis.", "Et si tu remuais un peu les choses ?"),
        PERFECT("💯", "Perfection", "Tu as ouvert une note parfaite.", "Certaines notes méritent une fête."),
        ALL_DONE("🏖️", "Libre !", "Tous tes devoirs à venir sont faits.", "Termine tout ce qu'il y a à faire…"),
        NIGHT("🦉", "Oiseau de nuit", "Ardoise ouverte entre minuit et 5 h du matin.", "Ardoise ne dort jamais. Et toi ?"),
        SEASON("🎄", "Esprit de fête", "Ardoise ouverte un jour de fête.", "Certains jours de l'année, Ardoise se déguise."),
        ANSWER("🌌", "La grande question", "Tu as demandé à l'IA la réponse à la grande question.", "La réponse est un nombre bien connu des fans de science-fiction."),
        JOKE("🤡", "Rigolo", "Tu as demandé une blague avec /blague.", "L'assistant connaît une commande secrète pour rire."),
        FOCUS("🧠", "Concentration maximale", "100 minutes de révision en une journée.", "Le mode révision récompense les plus motivés…"),
        MATHLETE("🧮", "Calculatrice humaine", "40 points ou plus au Calcul éclair.", "Un des jeux d'Ardoise demande d'avoir la tête bien faite."),
        // Christmas edition (findable while the festive decorations are on)
        ADVENT("📅", "Patience", "Tu as ouvert une case du calendrier de l'Avent.", "Pendant les fêtes, une carte de l'accueil cache 24 petites portes."),
        STAR("⭐", "Bonne étoile", "Tu as allumé l'étoile du sapin.", "Pendant les fêtes, le sapin de l'accueil aime qu'on touche son sommet… trois fois."),
        SANTA("🛷", "Traîneau en vue", "Le Père Noël a traversé ton écran.", "Pendant les fêtes, la guirlande cache un passage secret. Tapote-la plusieurs fois."),
        GIFTS("🎁", "Pluie de cadeaux", "Tu as secoué ton téléphone pendant les fêtes.", "Pendant les fêtes, secouer l'accueil ne donne pas que des confettis."),
        PRESENT("🎁", "Le cadeau", "Tu as ouvert le cadeau du réveillon.", "Le 24 décembre, à l'heure du goûter, quelque chose apparaît…"),
        TALE("📜", "Conte de Noël", "L'assistant t'a raconté une histoire de Noël.", "L'assistant connaît une commande secrète de saison : /noël."),
        WRAPPED("🎧", "DJ Ardoise", "Tu as regardé ton Ardoise Wrapped jusqu'au bout.", "Ton année mérite d'être racontée… en musique."),
        CAT("🐱", "Coucou le chat", "Le chat de la maison est venu te faire coucou.", "Un animal de l'icône du compte adore qu'on le chatouille. L'assistant, lui, comprend le chat."),
    }

    private val _found = MutableStateFlow<Set<String>>(emptySet())
    val found = _found.asStateFlow()

    /** Short text to show in a snackbar. */
    val message = MutableStateFlow<String?>(null)

    /** Changes every time confetti should rain over the app. */
    val confetti = MutableStateFlow(0L)

    /** Christmas surprises: falling gifts and Santa's sleigh crossing the screen. */
    val gifts = MutableStateFlow(0L)
    val sleigh = MutableStateFlow(0L)
    fun fireGifts() { gifts.value = System.nanoTime() }
    fun fireSleigh() { sleigh.value = System.nanoTime() }

    /** The house cat peeking over the bottom of the screen. */
    val cat = MutableStateFlow(0L)
    fun showCat(ctx: Context) { cat.value = System.nanoTime(); find(ctx, Egg.CAT, celebrate = false) }

    private var loaded = false
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("global", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        _found.value = prefs(ctx).getStringSet("eggs", emptySet()).orEmpty().toSet()
    }

    fun isFound(e: Egg) = e.name in _found.value

    /** Marks an egg as found; announces it the first time. Returns true when new. */
    fun find(ctx: Context, e: Egg, celebrate: Boolean = true): Boolean {
        load(ctx)
        if (isFound(e)) return false
        val next = _found.value + e.name
        _found.value = next
        prefs(ctx).edit().putStringSet("eggs", next).apply()
        val all = next.size == Egg.entries.size
        message.value = if (all) "🏆 Tous les easter eggs trouvés ! Tu es une légende."
        else "${e.emoji} Easter egg trouvé : ${e.title} (${next.size}/${Egg.entries.size})"
        if (celebrate || all) fireConfetti()
        return true
    }

    fun fireConfetti() { confetti.value = System.nanoTime() }

    fun reset(ctx: Context) {
        _found.value = emptySet()
        prefs(ctx).edit().remove("eggs").apply()
    }

    // ---------- Calendar surprises ----------

    data class Season(val greeting: String, val emoji: String, val snow: Boolean = false)

    /** Special greeting for holidays and odd hours, or null on an ordinary day. */
    fun season(now: LocalDateTime = LocalDateTime.now()): Season? {
        val md = MonthDay.from(now)
        return when {
            md == MonthDay.of(1, 1) -> Season("Bonne année", "🎉", snow = true)
            md == MonthDay.of(12, 31) -> Season("Bon réveillon", "🥂", snow = true)
            md >= MonthDay.of(12, 24) && md <= MonthDay.of(12, 26) -> Season("Joyeux Noël", "🎄", snow = true)
            md == MonthDay.of(10, 31) -> Season("Joyeux Halloween", "🎃")
            md == MonthDay.of(4, 1) -> Season("Poisson d'avril", "🐟")
            md == MonthDay.of(6, 21) -> Season("Bonne fête de la musique", "🎶")
            md == MonthDay.of(5, 4) -> Season("Que la Force soit avec toi", "✨")
            md == MonthDay.of(3, 14) -> Season("Joyeux jour de π (3,14…)", "🥧")
            else -> null
        }
    }

    /** Light snowfall on the home screen during winter holidays. */
    fun snowing(now: LocalDateTime = LocalDateTime.now()): Boolean {
        val md = MonthDay.from(now)
        return md >= MonthDay.of(12, 1) || md <= MonthDay.of(1, 6)
    }

    fun isNight(now: LocalDateTime = LocalDateTime.now()) = now.hour in 0..4

    fun isWeekendSoon(now: LocalDateTime = LocalDateTime.now()) =
        now.dayOfWeek == DayOfWeek.FRIDAY && now.hour >= 15

    // ---------- Little texts ----------

    val quotes = listOf(
        "« Le succès, c'est d'aller d'échec en échec sans perdre son enthousiasme. » — attribué à W. Churchill",
        "« L'éducation est l'arme la plus puissante pour changer le monde. » — Nelson Mandela",
        "« Ce n'est pas parce que les choses sont difficiles que nous n'osons pas, c'est parce que nous n'osons pas qu'elles sont difficiles. » — Sénèque",
        "« Rien n'est plus puissant qu'une idée dont l'heure est venue. » — Victor Hugo",
        "« La patience est amère, mais son fruit est doux. » — Rousseau",
        "« Tout ce que je sais, c'est que je ne sais rien. » — Socrate",
        "« Le génie, c'est 1 % d'inspiration et 99 % de transpiration. » — Thomas Edison",
        "Le savais-tu ? Une ardoise d'écolier était autrefois taillée dans de vraies pierres de schiste.",
        "Le savais-tu ? Le mot « école » vient du grec scholè, qui signifiait… « loisir ».",
        "Le savais-tu ? Le plus long mot de la langue française courante est « anticonstitutionnellement » (25 lettres).",
        "Le savais-tu ? Une pieuvre a trois cœurs. Pratique pour aimer les maths trois fois plus.",
        "Le savais-tu ? Le cerveau consomme environ 20 % de l'énergie du corps : réviser, c'est du sport.",
        "Astuce : réviser un peu chaque jour est plus efficace que tout la veille (merci la courbe de l'oubli).",
    )

    val jokes = listOf(
        "Pourquoi le livre de maths est-il toujours triste ? Parce qu'il a trop de problèmes. 📕",
        "Quel est le comble pour un professeur de géographie ? Perdre le nord. 🧭",
        "Que dit un zéro à un huit ? « Jolie ceinture ! » 0️⃣8️⃣",
        "Pourquoi les poissons détestent l'ordinateur ? À cause du net. 🐟",
        "Quel est le sport préféré des insectes ? Le cricket. 🦗",
        "Pourquoi les élèves de chimie aiment-ils les blagues ? Parce qu'elles provoquent des réactions. 🧪",
        "Un électron dit à un autre : « Je crois que j'ai perdu un électron. » — « Tu es sûr ? » — « Oui, je suis positif. » ⚡",
        "Pourquoi l'élève a-t-il apporté une échelle en cours ? Parce qu'il voulait passer au niveau supérieur. 🪜",
        "Que fait une fraise sur un cheval ? Tagada tagada… 🍓",
        "Le prof : « Conjugue le verbe marcher. » L'élève : « Je marche… tu marches… il marche… » Le prof : « Plus vite ! » L'élève : « Nous courons, vous courez, ils courent ! » 🏃",
    )

    /** Local answers of the assistant for secret prompts (null = send to the AI as usual). */
    fun secretAnswer(ctx: Context, text: String): String? {
        val t = text.trim().lowercase()
        Festive.secretAnswer(text)?.let { find(ctx, Egg.TALE); return it }
        return when {
            t.trim('!', '.', ' ') in setOf("miaou", "/miaou", "/chat", "meow") -> {
                showCat(ctx)
                "## 🐱 Miaou !\n\nQuelqu'un t'observe depuis le bas de l'écran… Touche-le pour le laisser retourner à sa sieste. 😴"
            }
            t.trim('!', '.', ' ') in setOf("/minuit", "joyeux noël", "joyeux noel") -> {
                ChristmasMidnight.launch(ctx, preview = true)
                "## 🎄 Joyeux Noël !\n\nUn petit aperçu de la surprise de minuit… Le 25 décembre à minuit pile, Ardoise s'ouvrira toute seule pour te la montrer. 🎅"
            }
            t == "/blague" || t == "/joke" -> {
                find(ctx, Egg.JOKE)
                "## 🤡 Blague du jour\n\n" + jokes.random() + "\n\n*Tape encore **/blague** pour en avoir une autre.*"
            }
            t == "42" || t.contains("grande question sur la vie") || t.contains("la vie, l'univers") -> {
                find(ctx, Egg.ANSWER)
                "## 🌌 42\n\nC'est la réponse à la grande question sur la vie, l'univers et le reste, calculée par l'ordinateur Pensées Profondes en 7,5 millions d'années (*Le Guide du voyageur galactique*, Douglas Adams).\n\nPour la question elle-même… il faudra réviser encore un peu. 😉"
            }
            else -> null
        }
    }
}
