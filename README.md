# MEASUREX AI 0.9

Application Android (Kotlin) : mesure en réalité augmentée, Scanner 3D, reconnaissance en direct, analyse de posture, mesure sur photo, calculs et historique.
Projet Android Studio standard (Gradle). Seule bibliothèque externe : ARCore (Google).

**Version candidate :** la réalité augmentée, le Scanner 3D et les nouveaux écrans n'ont encore tourné sur aucun téléphone. Suivre le plan d'essais avant un usage quotidien.

## Ouvrir dans Android Studio

1. Version requise : Android Studio **Panda (2025.3.1) ou plus récente**.
2. Décompresser l'archive dans un dossier au chemin court, sans accents (par exemple `C:\Dev\MeasureX`).
3. **File > Open** et choisir le dossier `MeasureX` (celui qui contient `settings.gradle.kts`). Ne pas utiliser « Import » ni créer un nouveau projet pour y coller les fichiers.
4. Rester connecté à Internet pendant la première synchronisation : Gradle 9.1.0, le plugin Android 9.0.1, la plateforme SDK 36, les Build Tools 36.0.0 et la bibliothèque ARCore 1.57.0 sont téléchargés. Accepter les licences du SDK si demandé.
5. Si Android Studio propose de mettre à niveau le plugin Android (« AGP Upgrade Assistant ») ou Gradle : refuser pour l'instant.
6. Brancher le téléphone (débogage USB activé) puis **Run**.

Tests : clic droit sur `app/src/test` > **Run tests**, ou `./gradlew testDebugUnitTest` (Windows : `.\gradlew.bat testDebugUnitTest`).
APK à partager : **Build > Build APK(s)**, résultat dans `app/build/outputs/apk/debug/`.

### En cas d'erreur de synchronisation

| Message | Action |
|---|---|
| « Incompatible Gradle JVM » ou erreur liée à Java | Settings > Build, Execution, Deployment > Build Tools > Gradle > **Gradle JDK** : choisir un JDK 21 |
| « Could not resolve … » ou délai dépassé | Vérifier la connexion, désactiver le mode hors ligne de Gradle, puis « Sync Project with Gradle Files » |
| SDK 36 manquant | Tools > SDK Manager : installer Android API 36 |
| La version d'AGP n'est pas prise en charge | Mettre à jour Android Studio |

Pour toute autre erreur : copier le **texte complet** de la fenêtre « Build » et le transmettre.

### Installation sur un téléphone qui a déjà un APK 0.2 à 0.4

Android Studio signe avec sa propre clé : l'installation sera refusée tant que l'ancienne application n'est pas désinstallée. **La désinstallation efface l'historique** (exporter en PDF avant si nécessaire).

## Mettre sur GitHub

Aucun dépôt n'est créé ni inclus. Le fichier `.gitignore` exclut déjà les dossiers générés, `local.properties` et les clés de signature.

## Contenu

| Emplacement | Rôle |
|---|---|
| `app/src/main/java/cm/measurex/app` | Écrans Android |
| `app/src/main/java/cm/measurex/domain` | Logique : unités, géométrie 2D et 3D, scan, exports, calculs, détections, posture |
| `app/src/main/assets` | Pages d'analyse, moteur MediaPipe, modèles, licences |
| `app/src/test` | 33 tests |
| `tools/pose_task.py` | Fabrication du modèle de posture |

## Fonctions

| Fonction | Contenu |
|---|---|
| Mesurer en réalité augmentée | Distance, hauteur, surface et périmètre, volume (base horizontale × hauteur). Chaque point est la médiane de plusieurs images ; une visée instable est refusée. Unités mm, cm, m, pouces, pieds |
| Contrôle de précision | Comparer une distance ou une hauteur à la longueur réelle : l'application affiche les écarts constatés sur ce téléphone |
| Scanner 3D | Capture guidée avec la profondeur ARCore, dimensions L × l × H, vue manipulable, export OBJ, PLY, STL, GLB |
| Reconnaître | En direct à la caméra, ou sur photo ; 80 catégories (sans portes ni fenêtres, sans segmentation) |
| Analyser | Points du corps et description de la posture sur photo ; dimensions estimées avec une référence ; non médical |
| Autres mesures | Photo avec référence, visée par inclinaison, règle virtuelle |
| Calculer | Géométrie, conversions, peinture, carrelage |
| Historique | Recherche, filtres, tri, modification, suppression, PDF, partage |
| Paramètres | Mode Standard ou Avancé, unités, calibration, caméra, traitement, données, confidentialité |

### Écarts par rapport à la maquette et au prompt maître (à valider)

- « Poids estimé » et « Posture correcte » ne sont pas affichés : une image ne permet pas d'estimer un poids de façon fiable, et juger une posture « correcte » serait un avis médical.
- Le volume d'un scan est celui de la boîte englobante, pas de l'objet. Le maillage exporté est « en blocs » ; le dessous de l'objet n'est pas reconstruit.
- Jetpack Compose, CameraX et Room sont remplacés par les vues Android, l'API Camera et SQLite.
- targetSdk 29 : installation directe seulement, pas encore une publication sur Google Play.

## Précision

Aucune précision n'est garantie. La réalité augmentée dépend de la lumière, de la texture des surfaces, de la distance et du mouvement. La « fiabilité » affichée reflète la stabilité du pointage, pas l'erreur réelle. Seul le bouton **Contrôler**, face à un mètre ruban, renseigne sur l'erreur réelle. Pas pour un usage médical, légal, ni pour une découpe sans vérification.

## Réalité augmentée et confidentialité

Il faut un téléphone compatible ARCore (le Galaxy S9+ figure dans la liste de Google, avec la Depth API) et l'application « Services Google Play pour la RA » (proposée à l'installation au premier lancement, connexion nécessaire à ce moment).
Cette application utilise les Services Google Play pour la RA (ARCore), fournis par Google LLC et régis par les Règles de confidentialité de Google : https://policies.google.com/privacy. Ces services sont une application distincte, avec ses propres autorisations et collectes.
Le code de MEASUREX AI ne déclare que l'autorisation Caméra. La bibliothèque ARCore peut ajouter des entrées au manifeste final : à consulter dans Android Studio (onglet « Merged Manifest » du manifeste).

## Vérifications faites avant livraison

- 33 tests de logique réussis (géométrie 3D, médiane des points, hauteur par visée, scan simulé d'une boîte, exports), avec Kotlin 2.0.21, hors Gradle.
- Fichiers OBJ, STL, GLB et PLY relus par un outil indépendant.
- Reconnaissance en direct (caméra simulée), reconnaissance sur photo et posture : essais réussis dans Chromium.
- Ressources et manifeste acceptés par `aapt2` ; tout le Kotlin compile contre le SDK 23 et des **déclarations ARCore de remplacement** écrites pour la vérification.

**Non vérifié :** la synchronisation et la compilation Gradle avec le vrai SDK 36 et le vrai ARCore (dépôts Google inaccessibles depuis l'environnement de développement), et tous les écrans sur un téléphone.

## Composants tiers

- ARCore SDK 1.57.0 (`com.google.ar:core`), soumis aux conditions supplémentaires ARCore : https://developers.google.com/ar/develop/terms

Sous licence Apache 2.0 (textes dans l'APK) :

- MediaPipe Tasks Vision 1.3.0 (paquet npm `@mediapipe/tasks-vision` de Google).
- `ssd_mobilenet_v2_coco_quant_postprocess.tflite`, dépôt `google-coral/test_data`, commit 104342d2.
- Modèles de posture BlazePose : paquet npm `@mediapipe/pose` 0.5.1675469404 (Google). Métadonnée de prétraitement ajoutée et fichiers regroupés par `tools/pose_task.py` ; poids inchangés.
- Bibliothèque standard Kotlin 2.0.21.

## Plan d'essais sur le téléphone

Réalité augmentée (pièce bien éclairée, sol ou table avec des détails) :

1. [ ] Premier lancement : démarrage, 3 pages de bienvenue, accueil avec « Mode : Avancé ».
2. [ ] Mesurer > Distance : accepter l'installation des services RA et la caméra ; l'image de la caméra est droite et non déformée.
3. [ ] Une feuille A4 : longueur attendue 29,7 cm. « Contrôler » avec la vraie valeur ; noter l'écart.
4. [ ] Refaire « Contrôler » sur 1 m, 2 m et 3 m mesurés au mètre ruban (noter les écarts).
5. [ ] Hauteur : viser le pied d'une porte, puis son sommet ; comparer.
6. [ ] Surface : les coins d'un tapis ou d'une pièce, « Terminer le contour » ; comparer à L × l.
7. [ ] Volume : un carton ; comparer à L × l × H.
8. [ ] « Annuler », « Effacer », toucher la valeur pour changer d'unité, enregistrer avec photo.
9. [ ] Cacher la caméra puis découvrir : message de suivi perdu, sans plantage. Quitter l'application et y revenir.
10. [ ] Scanner 3D : un carton mat de 20 à 40 cm sur une table ; un tour complet ; comparer L × l × H.
11. [ ] Faire tourner et zoomer le nuage ; exporter en OBJ puis STL ; ouvrir un fichier sur l'ordinateur.

Reconnaissance, autres mesures et données :

12. [ ] Reconnaître en direct, en mode avion : cadres sur une personne, une chaise ; Pause, Capturer, changer de caméra, Analyser.
13. [ ] Refuser la caméra (réglages Android) : chaque écran explique le refus sans se fermer brutalement.
14. [ ] Reconnaître sur photo ; Analyser une personne consentante ; « Estimer des dimensions » avec un mètre.
15. [ ] Mesure sur photo (4 coins), visée (1, 2, 4 m), règle calibrée avec une carte : comparer au mètre.
16. [ ] Calculer : rectangle 5 × 3 donne 15 m² ; peinture ; carrelage.
17. [ ] Historique : onglets, recherche, modifier, supprimer, PDF.
18. [ ] Paramètres : mode Standard masque la réalité augmentée ; « Tout supprimer » vide l'historique et les scans.

En cas de plantage : noter l'écran et la dernière action (ou joindre la sortie de `adb logcat`).
