package applet

import android.content.SharedPreferences

/**
 * What is stored under [key], or null when nothing is, or something of another type. Android's own readers throw at
 * another type, and one such value would then stop the start. Reading leaves it as it is, and every other key still counts.
 */
internal inline fun <reified T : Any> SharedPreferences.read(key: String): T? = all[key] as? T

/** The words in a stored set. Anything else in it is passed over. */
internal fun SharedPreferences.words(key: String): Set<String> = read<Set<*>>(key).orEmpty().filterIsInstance<String>().toSet()

/** Something of another type stands under [key]. Only a choice of the reader takes its place, never what X's page says. */
internal inline fun <reified T : Any> SharedPreferences.odd(key: String) = key in this && read<T>(key) == null
