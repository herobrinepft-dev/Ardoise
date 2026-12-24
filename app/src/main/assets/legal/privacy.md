<!-- version: 1 | label: 1.0 | consent: yes | summary: Première version de la politique de confidentialité. -->
# Politique de confidentialité

*Version 1.0 — en vigueur le 18 décembre 2026*

Ardoise est conçue pour garder un maximum de choses **sur ton téléphone**. Voici exactement ce qui part, où, et pourquoi.

## 1. Ce qui reste sur ton téléphone

- Tes identifiants École Directe (s'ils sont mémorisés), **chiffrés** avec une clé du système Android.
- Tes notes, ton emploi du temps, tes devoirs et tes messages, mis en cache pour fonctionner hors ligne.
- Tes réglages, ta photo de profil personnalisée, tes conversations avec l'assistant IA.

Tout cela est effacé quand tu te déconnectes ou que tu désinstalles l'application.

## 2. École Directe

Pour afficher tes informations, Ardoise échange directement avec les serveurs d'École Directe (Aplim), comme le site officiel. Ces données sont régies par la politique de confidentialité d'École Directe et de ton établissement.

## 3. Le serveur Ardoise (amis, conditions, préférences)

Quand tu acceptes ces documents, Ardoise crée un **compte anonyme** sur son serveur (Cloudflare Workers, base de données Turso). Il contient :

| Donnée | Pourquoi |
|---|---|
| Identifiant aléatoire et code d'ami | Te retrouver quand un ami saisit ton code |
| Empreinte (hachage) d'un jeton secret | Prouver que c'est bien ton téléphone, sans stocker le jeton lui-même |
| Nom affiché et classe (facultatifs, choisis par toi) | Les montrer à tes amis |
| Demandes d'amis et liste d'amis | Faire fonctionner les amis |
| Emploi du temps partagé (matières, horaires, et si tu le choisis salles et professeurs) | Le montrer **uniquement à tes amis acceptés**, jusqu'à la date d'expiration choisie |
| Préférences d'affichage (thème, couleurs…) | Les sauvegarder |
| Versions des CGU et de cette politique acceptées, avec la date | Prouver ton accord et te redemander si elles changent |

Le serveur **ne reçoit jamais** : ton identifiant ou ton mot de passe École Directe, tes notes, tes messages, ton adresse, ni ton nom complet (sauf si tu l'écris toi-même comme nom affiché).

Un emploi du temps partagé est supprimé de lui-même à sa date d'expiration (40 jours au maximum) ou dès que tu mets le partage en pause.

## 4. L'assistant IA (facultatif)

Seulement si tu l'actives et l'acceptes : tes questions, et si tu le choisis un résumé de tes notes et devoirs, sont envoyés au serveur d'IA configuré dans les réglages. **Ton nom, ton identifiant et ton établissement ne sont jamais envoyés à l'IA.**

## 5. Mises à jour

Ardoise vérifie les nouvelles versions sur GitHub. GitHub voit alors l'adresse IP de ton téléphone, comme pour n'importe quelle visite de site.

## 6. Pas de publicité, pas de pistage

Ardoise ne contient ni publicité, ni outil de mesure d'audience, ni traceur, et ne vend aucune donnée.

## 7. Durée de conservation

- Compte Ardoise : tant que tu l'utilises. Tu peux le supprimer à tout moment, et cela efface aussi tes amis, partages, préférences et l'historique de tes accords.
- Journaux techniques du serveur (adresse IP pour limiter les abus) : quelques jours au maximum.

## 8. Tes droits

Conformément au RGPD, tu peux accéder à tes données, les corriger, les supprimer, t'opposer à leur traitement ou en demander une copie. Depuis l'application : **Plus › Confidentialité** (supprimer mon compte Ardoise, consulter l'historique de mes accords). Pour toute autre demande, ouvre une « issue » sur github.com/herobrinepft-dev/Ardoise. Tu peux aussi saisir la CNIL (cnil.fr).

Si tu as moins de 15 ans, l'utilisation du serveur Ardoise (amis) nécessite l'accord d'un parent ou responsable légal.

## 9. Sécurité

Toutes les connexions sont chiffrées (HTTPS). Les clés d'accès à la base de données restent sur le serveur et ne sont jamais dans l'application.
