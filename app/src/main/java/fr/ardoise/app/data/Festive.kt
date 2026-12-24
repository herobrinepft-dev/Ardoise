package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.Month
import java.time.temporal.ChronoUnit

/**
 * Christmas edition: festive colours, garland, snow, advent calendar and seasonal surprises.
 * Automatic from 1 December to 6 January, or forced on / off in Personnaliser.
 * Device-wide setting (shared by all profiles), like the app icon.
 */
object Festive {
    enum class Mode(val label: String, val description: String) {
        AUTO("Auto", "Du 1er décembre au 6 janvier"),
        ON("Toujours", "Même en plein mois de juillet"),
        OFF("Jamais", "Aucune décoration"),
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("global", Context.MODE_PRIVATE)

    private val _active = MutableStateFlow(false)
    /** True while the Christmas decorations are shown. */
    val active = _active.asStateFlow()

    private val _colors = MutableStateFlow(true)
    /** Christmas colour palette (pine green, cranberry, gold) while [active]. */
    val colors = _colors.asStateFlow()

    fun mode(ctx: Context): Mode = runCatching { Mode.valueOf(prefs(ctx).getString("festive", "AUTO")!!) }.getOrDefault(Mode.AUTO)

    fun setMode(ctx: Context, m: Mode) {
        prefs(ctx).edit().putString("festive", m.name).apply()
        refresh(ctx)
    }

    fun setColors(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("festive_colors", on).apply()
        refresh(ctx)
    }

    fun refresh(ctx: Context, today: LocalDate = LocalDate.now()) {
        _active.value = when (mode(ctx)) {
            Mode.AUTO -> inSeason(today)
            Mode.ON -> true
            Mode.OFF -> false
        }
        _colors.value = prefs(ctx).getBoolean("festive_colors", true)
    }

    fun inSeason(d: LocalDate) = d.month == Month.DECEMBER || (d.month == Month.JANUARY && d.dayOfMonth <= 6)

    /** Days left before Christmas (0 on the 25th), null outside 1–25 December. */
    fun daysToChristmas(d: LocalDate = LocalDate.now()): Long? =
        if (d.month == Month.DECEMBER && d.dayOfMonth <= 25) ChronoUnit.DAYS.between(d, LocalDate.of(d.year, 12, 25)) else null

    fun headline(d: LocalDate = LocalDate.now()): String {
        val n = daysToChristmas(d)
        return when {
            n == null && d.month == Month.DECEMBER -> "Joyeuses fêtes de fin d'année"
            n == null -> "Bonne année ${if (d.month == Month.JANUARY) d.year else d.year + 1} !"
            n == 0L -> "Joyeux Noël !"
            n == 1L -> "C'est demain !"
            else -> "Noël dans $n jours"
        }
    }

    // ---------- Advent calendar ----------

    data class Door(val day: Int, val emoji: String, val title: String, val text: String)

    val doors = listOf(
        Door(1, "🎄", "C'est parti !", "Le calendrier de l'Avent d'Ardoise est ouvert. Une case par jour jusqu'à Noël : reviens demain !"),
        Door(2, "🍪", "Le savais-tu ?", "La tradition du sapin de Noël décoré viendrait d'Alsace, au XVIᵉ siècle. Sélestat en garde une trace écrite datée de 1521."),
        Door(3, "📚", "Astuce de révision", "Avant les vacances, fais une fiche d'une page par chapitre : tu la reliras en 2 minutes à la rentrée."),
        Door(4, "❄️", "Le savais-tu ?", "Aucun flocon de neige n'est identique… mais ils ont presque toujours six branches, à cause de la forme des molécules d'eau."),
        Door(5, "🤡", "Blague de saison", "Que dit un sapin à un autre sapin ? « Tu viens au bal ce soir ? Paraît qu'il y aura des boules ! »"),
        Door(6, "🎅", "Saint Nicolas", "Le 6 décembre, c'est la Saint-Nicolas, fêtée dans l'Est de la France, en Belgique et aux Pays-Bas. Bonne fête aux Nicolas !"),
        Door(7, "🧠", "Défi du jour", "Combien de cadeaux en tout dans la chanson « Les douze jours de Noël » ? (Réponse dans la case du 8.)"),
        Door(8, "🎁", "Réponse au défi", "364 cadeaux : presque un par jour de l'année ! 1 + 3 + 6 + 10 + … + 78."),
        Door(9, "☕", "Pause bien méritée", "Bois un grand verre d'eau, étire-toi et regarde au loin pendant 20 secondes. Tes yeux te remercient."),
        Door(10, "🌍", "Le savais-tu ?", "Au Japon, il est de tradition de manger du poulet frit le soir de Noël. En Islande, on s'offre des livres le 24 au soir."),
        Door(11, "🎶", "Le savais-tu ?", "« Vive le vent » est l'adaptation française de « Jingle Bells », peut-être écrite à l'origine pour… Thanksgiving."),
        Door(12, "✍️", "Astuce", "Note tout de suite les devoirs des vacances dans Ardoise : le « toi » du 3 janvier sera très content."),
        Door(13, "🌟", "Le savais-tu ?", "Le 13 décembre, c'est la Sainte-Lucie, fête de la lumière en Suède : les enfants portent des couronnes de bougies."),
        Door(14, "🤡", "Blague de saison", "Pourquoi le Père Noël n'a pas d'enfants ? Parce qu'il ne descend que par la cheminée !"),
        Door(15, "🦌", "Le savais-tu ?", "Les rennes sont les seuls cervidés dont les femelles ont aussi des bois. Les rennes du Père Noël seraient donc… des femelles !"),
        Door(16, "🧮", "Défi maths", "Un sapin grandit de 30 cm par an. Combien d'années pour qu'un sapin de 20 cm dépasse 2 m ? (Réponse : 7 ans, 2,30 m.)"),
        Door(17, "📖", "Lecture", "Une idée pour les vacances : « Un chant de Noël » de Charles Dickens (1843), à l'origine de l'expression « Scrooge »."),
        Door(18, "🎨", "Le savais-tu ?", "Le Père Noël était souvent habillé de vert ou de bleu avant que le rouge ne s'impose au XXᵉ siècle."),
        Door(19, "🏖️", "Vacances !", "Plus de réveil pendant quelques jours… mais garde un rythme régulier : ton cerveau aime la régularité."),
        Door(20, "🍫", "Le savais-tu ?", "La bûche de Noël rappelle une vraie bûche qu'on faisait brûler très longtemps dans la cheminée la nuit de Noël."),
        Door(21, "🌌", "Solstice d'hiver", "Aujourd'hui (ou presque), c'est la nuit la plus longue de l'année. Dès demain, les jours rallongent !"),
        Door(22, "💌", "Défi gentillesse", "Envoie un petit message à quelqu'un que tu n'as pas vu depuis longtemps. Ça ne coûte rien et ça fait du bien."),
        Door(23, "🎄", "Presque !", "Le sapin de Noël du Rockefeller Center à New York porte environ 50 000 ampoules. Ardoise, elle, n'en a que quelques-unes…"),
        Door(24, "✨", "Joyeux réveillon !", "Toute l'équipe (enfin… le développeur) d'Ardoise te souhaite un merveilleux Noël. Profite bien de tes proches ! 🎁"),
    )

    private fun adventKey(year: Int) = "advent_$year"

    fun openedDoors(ctx: Context, year: Int = LocalDate.now().year): Set<Int> =
        prefs(ctx).getStringSet(adventKey(year), emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    /** A door can be opened from its day in December (all of them in late December and in Festive ON mode). */
    fun canOpen(ctx: Context, day: Int, today: LocalDate = LocalDate.now()): Boolean = when {
        today.month == Month.DECEMBER -> today.dayOfMonth >= day
        today.month == Month.JANUARY && today.dayOfMonth <= 6 -> true
        else -> mode(ctx) == Mode.ON
    }

    fun open(ctx: Context, day: Int, year: Int = LocalDate.now().year): Boolean {
        val set = openedDoors(ctx, year)
        if (day in set) return false
        prefs(ctx).edit().putStringSet(adventKey(year), (set + day).map { it.toString() }.toSet()).apply()
        return true
    }

    // ---------- Assistant secrets ----------

    val stories = listOf(
        "## 🎄 Le sapin qui voulait réviser\n\nIl était une fois un petit sapin planté dans la cour d'un lycée. Chaque jour, il écoutait les cours par la fenêtre : les fonctions affines, Victor Hugo, la photosynthèse (sujet qu'il maîtrisait parfaitement).\n\nLe soir de Noël, on vint le chercher pour le décorer. « Attendez ! » dit-il. « Je n'ai pas fini le chapitre sur les suites ! »\n\nAlors on posa à son sommet, à la place de l'étoile, une petite ardoise. Et depuis, chaque 24 décembre, ce sapin récite à qui veut l'entendre que u(n+1) = u(n) + r.\n\n*Joyeux Noël ! 🌟*",
        "## 🦌 Le renne en retard\n\nComète, le plus jeune renne du Père Noël, arrivait toujours en retard à l'entraînement. Le 23 décembre, le Père Noël soupira : « Comète, sans emploi du temps, on n'y arrivera jamais. »\n\nComète installa alors une drôle d'application sur son sabot connecté. Notifications, rappels, cours en direct sur l'écran de verrouillage… Le 24 au soir, il fut le premier attelé, et même le premier à repérer qu'une cheminée avait été annulée (« cours annulé : cheminée en travaux »).\n\n*Moralité : un renne organisé en vaut deux. 🛷*",
        "## ❄️ Le flocon unique\n\nUn flocon de neige tombait doucement en se demandant à quoi il servait. « Nous sommes des milliards, personne ne me remarquera. »\n\nIl se posa sur le bonnet d'une élève qui rentrait du lycée, épuisée après un contrôle. Elle le regarda, vit ses six branches parfaites, et sourit pour la première fois de la journée.\n\n*Moralité : même tout petit, on peut illuminer la journée de quelqu'un. ✨*",
    )

    fun secretAnswer(text: String): String? {
        val t = text.trim().lowercase()
        return when {
            t == "/noel" || t == "/noël" || t == "/xmas" || t.contains("raconte-moi une histoire de noël") || t.contains("conte de noël") -> stories.random()
            t.contains("le père noël existe") || t.contains("le pere noel existe") ->
                "## 🎅 Grande question\n\nSelon des calculs très sérieux, le Père Noël devrait visiter environ 800 maisons… par seconde, le soir du 24 décembre. Physiquement impossible ?\n\nPeut-être. Mais l'esprit de Noël, lui, existe bel et bien : chaque fois que quelqu'un fait plaisir à quelqu'un d'autre. 🎁"
            else -> null
        }
    }
}
