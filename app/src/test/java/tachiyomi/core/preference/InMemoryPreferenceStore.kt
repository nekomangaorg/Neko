package tachiyomi.core.preference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

internal class InMemoryPreferenceStore(var commitSucceeds: Boolean = true) : PreferenceStore {

    private val preferences = mutableMapOf<String, InMemoryPreference<*>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> getOrCreate(key: String, defaultValue: T): InMemoryPreference<T> {
        return preferences.getOrPut(key) {
            InMemoryPreference(
                key = key,
                defaultValue = defaultValue,
                commitResultProvider = { commitSucceeds },
            )
        } as InMemoryPreference<T>
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> recordedPreference(key: String): InMemoryPreference<T>? {
        return preferences[key] as? InMemoryPreference<T>
    }

    override fun getString(key: String, defaultValue: String): Preference<String> =
        getOrCreate(key, defaultValue)

    override fun getLong(key: String, defaultValue: Long): Preference<Long> =
        getOrCreate(key, defaultValue)

    override fun getInt(key: String, defaultValue: Int): Preference<Int> =
        getOrCreate(key, defaultValue)

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
        getOrCreate(key, defaultValue)

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
        getOrCreate(key, defaultValue)

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        getOrCreate(key, defaultValue)

    override fun <T> getObjectFromString(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> = getOrCreate(key, defaultValue)

    override fun <T> getObjectFromInt(
        key: String,
        defaultValue: T,
        serializer: (T) -> Int,
        deserializer: (Int) -> T,
    ): Preference<T> = getOrCreate(key, defaultValue)

    override fun getAll(): Map<String, *> =
        preferences.filterValues { it.isSet() }.mapValues { (_, pref) -> pref.get() }
}

internal class InMemoryPreference<T>(
    private val key: String,
    private val defaultValue: T,
    private val commitResultProvider: () -> Boolean = { true },
) : Preference<T> {

    private var hasValue = false
    private val state = MutableStateFlow(defaultValue)

    var setCallCount: Int = 0
        private set

    var setAndCommitCallCount: Int = 0
        private set

    var deleteCallCount: Int = 0
        private set

    override fun key(): String = key

    override fun get(): T = if (hasValue) state.value else defaultValue

    override fun set(value: T) {
        setCallCount++
        hasValue = true
        state.value = value
    }

    override fun setAndCommit(value: T): Boolean {
        setAndCommitCallCount++
        val committed = commitResultProvider()
        if (committed) {
            hasValue = true
            state.value = value
        }
        return committed
    }

    override fun isSet(): Boolean = hasValue

    override fun delete() {
        deleteCallCount++
        hasValue = false
        state.value = defaultValue
    }

    override fun defaultValue(): T = defaultValue

    override fun changes(): Flow<T> = state

    override fun stateIn(scope: CoroutineScope): StateFlow<T> =
        state.stateIn(scope, SharingStarted.Eagerly, get())
}
