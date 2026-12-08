// Même chaîne d'outils que Firefox 161 (AGP 9.4.1 + Kotlin 2.4.21) : GeckoView et ses
// dépendances AndroidX sont compilés avec elle.
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
