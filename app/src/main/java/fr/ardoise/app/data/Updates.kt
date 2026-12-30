package fr.ardoise.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.work.*
import fr.ardoise.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** A published version: from GitHub Releases, or from the changelog bundled in the app. */
data class Release(
    val version: String,
    val title: String,
    val notes: String,          // markdown
    val date: LocalDate?,
    val apkUrl: String? = null,
    val apkSize: Long = 0,
    val wearApkUrl: String? = null,
)

/** Built-in history, so "Nouveautés" works even without network / repository. */
object Changelog {
    val entries = listOf(
        Release(
            "1.10.0", "Compatible Pronote", """
- 🟩 **Pronote** : ton établissement utilise Pronote ? Sur l'écran de connexion, touche **Ton établissement utilise Pronote ?**, puis prends en photo le QR code de Pronote (même via un ENT) ou entre tes identifiants. Notes et moyennes, emploi du temps et devoirs (que tu peux cocher) sont là, dans la même app.
- 🔒 Tes identifiants Pronote ne vont qu'au serveur Pronote de ton établissement, chiffrés sur ton téléphone.
- 📄 Nouvelles **conditions d'utilisation (2.0)** et **politique de confidentialité (3.0)** pour Pronote.
- ℹ️ Pas encore avec Pronote : messagerie, vie scolaire, documents et comptes parents.
""".trim(), LocalDate.of(2026, 12, 30),
        ),
        Release(
            "1.9.1", "Fin de l'édition de Noël", """
- 🧹 **Noël est passé** : les décorations de Noël (guirlande, neige, couleurs, sapin…) disparaissent automatiquement après le 26 décembre, et reviendront le 1er décembre. Tu peux toujours les forcer dans **Personnaliser**.
- 🎄 **Rendez-vous à minuit** : l'an prochain, le 25 décembre à minuit pile, Ardoise s'ouvrira toute seule pour te souhaiter un joyeux Noël, avec une animation (feux d'artifice, traîneau du Père Noël…). Elle peut s'afficher sur l'écran verrouillé, sans montrer tes notes.
""".trim(), LocalDate.of(2026, 12, 30),
        ),
        Release(
            "1.9.0", "Bulletins, documents et visite guidée", """
- 📚 **Bulletins et documents** : retrouve tous tes bulletins et documents, classés par année, dans Mon compte › Vie scolaire.
- 🗄️ **Archives** : les années passées sont à un geste, avec une recherche dans toutes les années.
- 👀 Visionneuse intégrée avec zoom, partage et ouverture dans une autre appli. Les documents ouverts restent disponibles hors ligne.
- 👋 **Visite guidée** animée après la première connexion, à revoir dans Mon compte › Présentation d'Ardoise.
- 💬 **Nouvelle messagerie** : onglets Tout / École / Élèves, messages rangés par période, avatars colorés et filtre « non lus ».
- 🍽️ **Cartes de cantine** : ajoute ton badge du self (à la main ou depuis une photo du code-barres) et présente-le au lecteur directement avec ton téléphone, en luminosité maximale. Ta carte École Directe est ajoutée toute seule si ton établissement la partage.
- 🍴 **TurboSelf** : connecte ton compte de cantine pour voir ton solde (et les repas qu'il te reste), réserver ou annuler tes repas de la semaine, consulter ton historique et afficher ton QR code du self.
- 🔒 **Assistant IA en HTTPS** : il passe maintenant par le site d'Ardoise, avec une connexion chiffrée (la connexion directe reste disponible dans les réglages de l'IA).
- 🔗 **Partage par lien** : invite tes potes avec un lien du site officiel (ardoise-eleve.pages.dev). Un simple toucher ouvre Ardoise et pré-remplit ton code d'ami ; il y a aussi un QR code à faire scanner.
- 🐱 Un nouvel easter egg tout doux s'est caché dans l'appli…
""".trim(), LocalDate.of(2026, 12, 24),
        ),
        Release(
            "1.8.1", "Les amis en ligne", """
- 👋 **Les codes amis fonctionnent** : Ardoise est maintenant reliée à son serveur. Partage ton code, ajoute tes potes et compare vos emplois du temps si vous le souhaitez.
- 🔒 À la première ouverture, accepte les CGU et la politique de confidentialité pour activer les amis.
- 🛠️ Les textes indiquent maintenant le bon chemin : touche ta photo de profil sur l'accueil pour ouvrir **Mon compte**.
""".trim(), LocalDate.of(2026, 12, 24),
        ),
        Release(
            "1.8.0", "Ardoise Wrapped", """
- 🎧 **Ardoise Wrapped** : revis ton année en story animée ! Tes notes, ton top 5 des matières, ta moyenne, ta meilleure note, ta courbe de progression, ta semaine type, tes devoirs, tes révisions et tes records.
- ❓ Un **quiz** pour deviner ta meilleure matière, et une **carte de personnalité** à retourner.
- 🎵 **Ta musique de fond** : choisis le morceau de ton choix sur ton téléphone avec le bouton 🎵, Ardoise s'en souvient.
- 📤 Partage ta carte récap en image.
- ⌚ Montre : « Noël demain » s'affiche la veille de Noël.
- 🥚 Un nouvel easter egg à trouver.
""".trim(), LocalDate.of(2026, 12, 24),
        ),
        Release(
            "1.7.0", "Réveillon, révisions et jeux", """
- 🛠️ **Correction** : pendant les vacances, une notification « Congé » restait affichée toute la journée. Les congés et jours fériés ne sont plus pris pour des cours.
- 🏖️ L'emploi du temps affiche maintenant les **vacances** et jours fériés, avec la date de reprise.
- 🎁 Le 24 décembre, à l'heure du goûter, garde un œil sur ton écran…
- ⏱️ **Mode révision** : chrono de concentration (15 à 50 min) avec pauses automatiques, notification sur l'écran verrouillé, statistiques par jour et par matière, et série de jours 🔥.
- ✅ **Mes tâches** : ajoute tes propres choses à faire dans l'onglet Devoirs (date, matière, importante).
- 🎮 **Jeux** : *Calcul éclair* (60 s de calcul mental) et *Attrape-flocons*, avec records.
- ✨ **Mon bilan** : ton année en quelques chiffres, façon story, à partager.
- 🥚 Deux nouveaux easter eggs à trouver.
""".trim(), LocalDate.of(2026, 12, 24),
        ),
        Release(
            "1.6.0", "Édition de Noël et amis par code", """
- 🎄 **Édition de Noël** : couleurs sapin, canneberge et or, guirlande lumineuse, neige, sapin animé et **calendrier de l'Avent** (une case par jour). Réglable dans Personnaliser, avec une nouvelle icône « Noël ».
- 🎁 De nouvelles surprises de saison sont cachées dans l'application…
- 👋 **Amis par code** : chacun a un code unique (ex. K7P2-9QXM) à copier ou partager. Demandes d'amis à accepter ou refuser, annulation, suppression à tout moment.
- 📅 L'emploi du temps partagé se met à jour tout seul pour tes amis, jusqu'à la date que tu choisis.
- 🔒 **CGU et politique de confidentialité** à accepter, avec historique de tes accords dans Mon compte › Confidentialité. Suppression de ton compte en ligne en un appui.
- ☁️ Sauvegarde de tes préférences et clé de récupération pour changer de téléphone.
- ⌚ Montre : couleurs et compte à rebours de Noël.
""".trim(), LocalDate.of(2026, 12, 18),
        ),
        Release(
            "1.5.0", "Surprises cachées", """
- **Easter eggs** : Ardoise cache désormais une dizaine de petites surprises… à toi de les trouver ! 🥚
- Confettis, citations, saisons : certains jours de l'année, l'application se déguise.
""".trim(), LocalDate.of(2026, 12, 16),
        ),
        Release(
            "1.4.0", "Mode démo", """
- **Découvrir sans compte** : un bouton sur l'écran de connexion ouvre Ardoise avec un élève et des données fictifs (notes, emploi du temps, devoirs, messages, vie scolaire).
- Toutes les fonctions s'essaient en démo : moyennes et simulateur, cours en direct, widget, assistant IA, Parcoursup, montre.
- Bandeau « Mode démo » sur l'accueil, avec un bouton pour se connecter à son vrai compte.
""".trim(), LocalDate.of(2026, 12, 16),
        ),
        Release(
            "1.3.0", "Comptes, amis et Parcoursup", """
- **Plusieurs comptes** : ajoute tes comptes École Directe et passe de l'un à l'autre sans te reconnecter.
- **Tes potes dans ton planning** : partage ton emploi du temps par QR code ou lien, vois vos cours en commun (« Avec Léa »), vos permanences et vos créneaux libres.
- **Parcoursup** : recherche parmi les ~14 000 formations (Open Data officiel), statistiques d'admission et analyse de ton dossier par l'IA.
- **Personnalisation** : 11 palettes, 15 icônes d'application, aperçu avant d'appliquer, synchronisé avec la montre.
- **Mises à jour intégrées** : vérification automatique, nouveautés et installation en un geste.
""".trim(), LocalDate.of(2026, 12, 16),
        ),
        Release(
            "1.2.0", "Cours en direct et montre", """
- **Cours en direct** sur l'écran verrouillé : matière, salle et temps restant (Live Update sur Android 16).
- **Widget** « Cours en direct » pour l'écran d'accueil.
- **Wear OS** : nouvelle interface Material 3, complications, tuile, devoirs à cocher depuis la montre.
""".trim(), LocalDate.of(2026, 12, 14),
        ),
        Release(
            "1.1.0", "IA, notifications et Liquid Glass", """
- **Assistant IA** : analyse des notes, fiches de révision, exercices personnalisés.
- **Notifications** : nouvelles notes, devoirs, messages, vie scolaire, cours annulés.
- **Photo et icône de profil** personnalisables.
- **Style Liquid Glass** optionnel.
- Version **Wear OS**.
""".trim(), LocalDate.of(2026, 12, 10),
        ),
        Release("1.0.0", "Première version", "- Notes, moyennes, emploi du temps, devoirs, vie scolaire et messagerie École Directe.", LocalDate.of(2026, 12, 8)),
    )
}

object Updates {
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("global", Context.MODE_PRIVATE)

    val current: String get() = BuildConfig.VERSION_NAME

    fun repo(ctx: Context): String = prefs(ctx).getString("update_repo", null) ?: BuildConfig.UPDATE_REPO
    fun setRepo(ctx: Context, repo: String) = prefs(ctx).edit().putString("update_repo", repo.trim().removePrefix("https://github.com/").trimEnd('/')).apply()

    fun autoCheck(ctx: Context) = prefs(ctx).getBoolean("update_auto", true)
    fun setAutoCheck(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("update_auto", on).apply()
        schedule(ctx)
    }

    /** Compares "1.10.2" with "1.9" numerically. */
    fun isNewer(candidate: String, than: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').mapNotNull { it.toIntOrNull() }
        val a = parts(candidate); val b = parts(than)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Releases published on GitHub, newest first. */
    suspend fun fetchReleases(ctx: Context): List<Release> = withContext(Dispatchers.IO) {
        val repo = repo(ctx)
        if (!Regex("[\\w.-]+/[\\w.-]+").matches(repo)) throw IllegalStateException("Aucun dépôt de mises à jour configuré.")
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases?per_page=15")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Ardoise-Android")
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) throw IllegalStateException("Dépôt « $repo » introuvable.")
            if (!r.isSuccessful) throw IllegalStateException("GitHub a répondu ${r.code}.")
            val arr = JSONArray(r.body!!.string())
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
                .map { o ->
                    val assets = o.optJSONArray("assets").objects()
                    val apks = assets.filter { it.str("name").endsWith(".apk", true) }
                    val phone = apks.firstOrNull { !it.str("name").contains("wear", true) }
                    val wear = apks.firstOrNull { it.str("name").contains("wear", true) }
                    Release(
                        version = o.str("tag_name").removePrefix("v"),
                        title = o.str("name").ifBlank { o.str("tag_name") },
                        notes = o.str("body"),
                        date = parseDate(o.str("published_at")),
                        apkUrl = phone?.str("browser_download_url"),
                        apkSize = phone?.optLong("size") ?: 0,
                        wearApkUrl = wear?.str("browser_download_url"),
                    )
                }
        }
    }

    /** The newest release strictly newer than the installed version, if any. */
    suspend fun check(ctx: Context): Release? {
        val latest = fetchReleases(ctx).firstOrNull { it.apkUrl != null } ?: return null
        prefs(ctx).edit().putLong("update_last_check", System.currentTimeMillis()).apply()
        return latest.takeIf { isNewer(it.version, current) }
    }

    fun lastCheck(ctx: Context) = prefs(ctx).getLong("update_last_check", 0)

    /** Downloads the APK into the cache, reporting progress in [0,1]. */
    suspend fun download(ctx: Context, release: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "Ardoise-${release.version}.apk")
        val req = Request.Builder().url(release.apkUrl!!).header("User-Agent", "Ardoise-Android").build()
        http.newBuilder().callTimeout(10, TimeUnit.MINUTES).build().newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Téléchargement impossible (${r.code}).")
            val body = r.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        o.write(buf, 0, n); done += n
                        if (total > 0) progress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        out
    }

    fun canInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Hands the APK to the system installer (same signature → updates in place, data kept). */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    // ---------- Background check ----------

    private const val WORK = "ardoise_update_check"

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!autoCheck(ctx) || repo(ctx).isBlank()) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    fun notifiedVersion(ctx: Context) = prefs(ctx).getString("update_notified", "") ?: ""
    fun setNotified(ctx: Context, v: String) = prefs(ctx).edit().putString("update_notified", v).apply()
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val rel = runCatching { Updates.check(ctx) }.getOrElse { return Result.success() } ?: return Result.success()
        if (Updates.notifiedVersion(ctx) == rel.version) return Result.success()
        Notifier.createChannels(ctx)
        val firstLine = rel.notes.lines().firstOrNull { it.isNotBlank() }?.trim()?.removePrefix("- ")?.replace("**", "").orEmpty()
        Notifier.post(
            ctx, Notifier.Channel.UPDATES, "update".hashCode(),
            "Ardoise ${rel.version} est disponible",
            firstLine.ifBlank { "Touchez pour voir les nouveautés et installer la mise à jour." },
            "updates",
        )
        Updates.setNotified(ctx, rel.version)
        return Result.success()
    }
}
