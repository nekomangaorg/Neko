package eu.kanade.tachiyomi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.nekomanga.core.network.NetworkPreferences
import tachiyomi.core.network.PREF_DOH_360
import tachiyomi.core.network.PREF_DOH_ADGUARD
import tachiyomi.core.network.PREF_DOH_ALIDNS
import tachiyomi.core.network.PREF_DOH_CLOUDFLARE
import tachiyomi.core.network.PREF_DOH_CONTROLD
import tachiyomi.core.network.PREF_DOH_DNSPOD
import tachiyomi.core.network.PREF_DOH_GOOGLE
import tachiyomi.core.network.PREF_DOH_NJALLA
import tachiyomi.core.network.PREF_DOH_QUAD101
import tachiyomi.core.network.PREF_DOH_QUAD9
import tachiyomi.core.network.PREF_DOH_SHECAN
import tachiyomi.core.preference.InMemoryPreference
import tachiyomi.core.preference.InMemoryPreferenceStore

class MigrationsTest {

    @Test
    fun `given retired Mullvad DoH ID 9 when migrateRetiredDohProvider then preference is migrated to Quad9`() {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>
        dohProvider.set(Migrations.RETIRED_PREF_DOH_MULLVAD)
        assertEquals(9, Migrations.RETIRED_PREF_DOH_MULLVAD)
        assertTrue(dohProvider.isSet())

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertTrue(dohProvider.isSet())
        assertEquals(PREF_DOH_QUAD9, dohProvider.get())
        assertEquals(2, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }

    @ParameterizedTest(name = "providerId={0}")
    @ValueSource(
        ints =
            [
                PREF_DOH_CLOUDFLARE,
                PREF_DOH_GOOGLE,
                PREF_DOH_ADGUARD,
                PREF_DOH_QUAD9,
                PREF_DOH_ALIDNS,
                PREF_DOH_DNSPOD,
                PREF_DOH_360,
                PREF_DOH_QUAD101,
                PREF_DOH_CONTROLD,
                PREF_DOH_NJALLA,
                PREF_DOH_SHECAN,
            ],
    )
    fun `given valid DoH provider IDs when migrateRetiredDohProvider then preference values remain set and unchanged`(
        providerId: Int,
    ) {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>
        dohProvider.set(providerId)

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertTrue(dohProvider.isSet(), "Expected provider ID $providerId to remain set")
        assertEquals(providerId, dohProvider.get())
        assertEquals(1, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }

    @Test
    fun `given explicitly set default -1 DoH provider when migrateRetiredDohProvider then preference remains -1 without changes`() {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>
        dohProvider.set(-1)

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertTrue(dohProvider.isSet())
        assertEquals(-1, dohProvider.get())
        assertEquals(1, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }

    @Test
    fun `given unset DoH provider when migrateRetiredDohProvider then preference remains unset at default -1`() {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertFalse(dohProvider.isSet())
        assertEquals(-1, dohProvider.get())
        assertEquals(0, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }

    @Test
    fun `given retired Mullvad DoH ID 9 when migrateRetiredDohProvider called repeatedly then operation is idempotent`() {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>
        dohProvider.set(Migrations.RETIRED_PREF_DOH_MULLVAD)

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)
        Migrations.migrateRetiredDohProvider(preferenceStore)
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertTrue(dohProvider.isSet())
        assertEquals(PREF_DOH_QUAD9, dohProvider.get())
        assertEquals(2, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }

    @Test
    fun `given valid DoH provider when migrateRetiredDohProvider called repeatedly then preference stays preserved`() {
        // Given
        val preferenceStore = InMemoryPreferenceStore()
        val dohProvider =
            NetworkPreferences(preferenceStore).dohProvider() as InMemoryPreference<Int>
        dohProvider.set(PREF_DOH_CLOUDFLARE)

        // When
        Migrations.migrateRetiredDohProvider(preferenceStore)
        Migrations.migrateRetiredDohProvider(preferenceStore)

        // Then
        assertTrue(dohProvider.isSet())
        assertEquals(PREF_DOH_CLOUDFLARE, dohProvider.get())
        assertEquals(1, dohProvider.setCallCount)
        assertEquals(0, dohProvider.deleteCallCount)
    }
}
