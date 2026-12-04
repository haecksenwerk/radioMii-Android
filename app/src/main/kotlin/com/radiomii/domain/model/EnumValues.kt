package com.radiomii.domain.model

// Stored values may be unknown, e.g. after a downgrade: fall back instead of throwing.
inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
