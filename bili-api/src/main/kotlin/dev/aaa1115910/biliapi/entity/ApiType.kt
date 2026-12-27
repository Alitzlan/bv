package dev.aaa1115910.biliapi.entity

enum class ApiType {
    Web, App;

    companion object {
        // Values already stored by TV and mobile are ordinals. Never reorder them.
        val default = App
        fun fromPreference(value: Int?) = value?.let { entries.getOrNull(it) } ?: default
    }
}