# Écrin

<img src="docs/icone.png" width="84" alt="Icône d’Écrin" />

Écrin affiche une demande d’authentification Android à l’ouverture des applis sélectionnées, avec Pixel Launcher comme écran d’accueil. La sélection est enregistrée localement sur le téléphone.

[Télécharger l’APK signé](https://github.com/mooosmad/ecrin/releases/latest/download/ecrin.apk) · [Voir les versions](https://github.com/mooosmad/ecrin/releases)

Écrin nécessite Android 11 ou une version ultérieure. Le flou des fenêtres dépend de la prise en charge d’Android. La version 0.2.2 a été testée sous Android 17.

<img src="docs/photos-empreinte.png" width="300" alt="Google Photos floutée derrière la demande d’empreinte Android d’Écrin" />

## Sur le Pixel

1. Installe ou mets à jour Écrin avec l’APK.
2. Dans Écrin, touche **Ouvrir Accessibilité**. Ouvre **Applications téléchargées → Écrin**, puis confirme l’activation du service. Si Android bloque l’activation après l’installation de l’APK, l’option **Autoriser les paramètres restreints** se trouve dans **Informations sur l’application → ⋮**, quand elle est disponible. [Aide Android](https://support.google.com/android/answer/12623953?hl=fr)
3. Reviens dans Écrin et sélectionne les applis à protéger. Une mise à jour depuis Verrou Pixel conserve tes sélections.
4. Depuis Pixel Launcher, touche l’icône habituelle de l’appli. Écrin masque son écran et laisse Android demander la biométrie ou le code. Si tu annules, le masque reste en place et **Nouvelle tentative** relance le dialogue. Le geste **Retour** depuis le masque ramène à l’accueil. Quitter l’appli réactive la demande.

Les anciennes versions utilisaient la suspension Android. Si tu mets à jour un autre téléphone qui utilise encore cette version, réactive d’abord les applis suspendues avec le bouton **Ouvrir** de l’ancienne version. Les sélections seront conservées. La version actuelle fonctionne sans Shizuku.

## Portée du masquage

Le service d’accessibilité reçoit le nom de l’appli quand Android signale un changement de fenêtre. Il ne lit pas le contenu, ne prend pas de capture et n’envoie aucune donnée. Écrin applique le même flou système derrière la demande d’authentification et derrière **Nouvelle tentative**. Quand Android désactive le flou, l’écran utilise un fond opaque. [Accessibilité Android](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo) · [Flou des fenêtres](https://source.android.com/docs/core/display/window-blurs)

Android signale l’ouverture après son début. Selon l’appli et l’appareil, un bref aperçu peut apparaître avant le masque. Les notifications et les aperçus des applis récentes restent gérés par Android. Le service doit être actif. La protection avancée d’Android 17 peut empêcher son activation. [Protection avancée](https://blog.google/security/android-advanced-protection-updates/)

## Compiler les sources

Le script `./build.sh` utilise Java 17 ou plus récent, le SDK Android 37.0 et les Build Tools 36.0.0. Si nécessaire, indique le chemin du SDK avec `ANDROID_SDK_ROOT`. Le script produit `build/verrou-pixel.apk`.

Le premier build crée une clé de test locale dans `build/verrou-pixel-debug.p12`. Conserve-la pour mettre à jour les installations qui utilisent cette clé.
