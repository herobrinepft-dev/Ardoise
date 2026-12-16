# Ardoise

**Ardoise** est une application Android alternative, moderne et élégante pour **École Directe**.

Elle permet de consulter ses notes, devoirs, emploi du temps et messages de façon beaucoup plus claire et agréable que l’application officielle, tout en restant connectée directement aux serveurs d’École Directe.

---

## Fonctionnalités

### Notes & Moyennes
- Consultation des notes avec coefficients
- Calcul automatique des moyennes
- Affichage des **moyennes de classe**
- Graphiques et tendances
- **Simulateur de notes** : ajoutez des notes fictives pour voir l’impact sur vos moyennes

### Devoirs
- Liste claire des devoirs et contrôles
- Suivi des devoirs à faire
- Notifications des nouveaux devoirs

### Emploi du temps
- Emploi du temps lisible et moderne
- Widget « Prochain cours »
- Vue claire des salles et professeurs

### Vie scolaire
- Messages et messagerie
- Absences, retards et sanctions
- Résumé clair des informations importantes

### Assistant IA
- Analyse intelligente de vos notes
- Conseils personnalisés pour progresser
- Identification des matières prioritaires

### Autres
- Mode sombre
- Widgets Android
- Support **Wear OS**
- Connexion directe aux serveurs d’École Directe (sans intermédiaire)

---

## Captures d’écran

> *(Ajoutez ici vos captures d’écran)*

| Accueil | Notes | Simulateur | Emploi du temps |
|---------|-------|------------|-----------------|
| ![Home](screenshots/home.png) | ![Notes](screenshots/notes.png) | ![Simulateur](screenshots/simulator.png) | ![EDT](screenshots/schedule.png) |

---

## Technologies

- **Kotlin**
- **Jetpack Compose**
- Architecture moderne (ViewModel, Room, WorkManager…)
- Connexion directe à l’API officielle d’École Directe
- Support Wear OS

---

## Installation

### Téléchargement
- Téléchargez la dernière version de l’APK : [Ardoise-1.2.0.apk](./Ardoise-1.2.0.apk)
- Ou installez-la via les stores si disponible

### Prérequis
- Android 8.0 (API 26) ou supérieur
- Un compte École Directe valide

---

## Confidentialité & Sécurité

- Ardoise se connecte **directement** aux serveurs d’École Directe.
- Vos identifiants et données ne passent par aucun serveur tiers.
- Aucune donnée personnelle n’est collectée ou stockée en dehors de votre appareil (sauf le cache local nécessaire au fonctionnement).
- L’Assistant IA fonctionne de manière limitée et ne partage pas vos notes.

---

## Avertissement

Ardoise est une application **non officielle**.  
École Directe est une marque déposée de son propriétaire respectif.  
Cette application n’est en aucun cas affiliée, approuvée ou sponsorisée par École Directe / Index Éducation.

L’utilisation de cette application se fait sous votre propre responsabilité.

---

## Feuille de route (idées à venir)

- [ ] Graphiques d’évolution des moyennes
- [ ] Mode Objectif (moyenne cible)
- [ ] Comparateur de formations Parcoursup
- [ ] Simulateur de chances d’admission
- [ ] Groupes de classe / partage de devoirs
- [ ] Version parent (lecture seule)
- [ ] Export PDF du relevé de notes
- [ ] Amélioration de l’Assistant IA

---

## Contribution

Les retours et suggestions sont les bienvenus !  
N’hésitez pas à ouvrir une issue ou à proposer des améliorations.

---

## Licence

Ce projet est fourni à titre éducatif et personnel.  
Tous droits réservés.

---

**Ardoise** — Une meilleure façon de suivre sa scolarité.  
Fait avec ❤️ pour les élèves.

---

## Version iPhone, iPad et Apple Watch

Le dossier `ios/` contient la version SwiftUI (iOS 17+, watchOS 10+) : toutes les fonctionnalités Android, widgets d'écran d'accueil et verrouillé,
Activité en direct (cours en cours dans la Dynamic Island) et app Apple Watch.

L'IPA est construite automatiquement par GitHub Actions (onglet **Actions → iOS (IPA)**, artefact `Ardoise-ipa`, ou jointe aux Releases `v*`)
et s'installe avec [Sideloadly](https://sideloadly.io) et un identifiant Apple.
