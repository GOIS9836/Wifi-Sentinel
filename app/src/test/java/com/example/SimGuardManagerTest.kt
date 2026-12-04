package com.example

import android.content.Context
import android.telephony.TelephonyManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.SimSlotState
import com.example.data.model.SimSlotTelemetry
import com.example.security.MacSanitizer
import com.example.service.SimGuardManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SimGuardManagerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        SimGuardManager.init(context, customDatabase = db)
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun trustedSlot(
        slotIndex: Int = 0,
        carrier: String = "Econet Wireless +263772528739",
        mccMnc: String = "64804",
        networkType: Int = TelephonyManager.NETWORK_TYPE_LTE,
        radioGen: String = "4G LTE",
        is2g: Boolean = false
    ): SimSlotTelemetry {
        val sanitizedCarrier = MacSanitizer.sanitizeTelecomPii(carrier)
        val hash = MacSanitizer.hashIdentifier("SLOT=$slotIndex|SUB=1|OP=$mccMnc|ISO=ZW|CARRIER=$sanitizedCarrier")
        return SimSlotTelemetry(
            slotIndex = slotIndex,
            subscriptionId = 1,
            carrierName = sanitizedCarrier,
            mccMnc = mccMnc,
            countryIso = "ZW",
            simState = SimSlotState.READY,
            radioGeneration = radioGen,
            networkTypeCode = networkType,
            isRoaming = false,
            isEmbeddedEsim = false,
            is2gDowngradeRisk = is2g,
            isBaselineLocked = false,
            pseudonymHash = hash,
            displaySlotTag = "SIM ${slotIndex + 1}"
        )
    }

    @Test
    fun `lock baseline is idempotent f(f(x)) equals f(x) with zero drift`() = runBlocking {
        SimGuardManager.ensureInitializedSync(context)
        db.trustedSimBaselineDao().clearAll()
        db.simGuardEventDao().clearAll()

        val slot = trustedSlot()
        val first = SimGuardManager.lockCurrentSimBaseline(listOf(slot))
        assertTrue(first.success)
        assertTrue(first.stateChanged)

        val second = SimGuardManager.lockCurrentSimBaseline(listOf(slot))
        assertTrue(second.success)
        assertFalse("Second lock invocation must report zero state drift", second.stateChanged)

        val baselines = db.trustedSimBaselineDao().getAllBaselinesList()
        assertEquals(1, baselines.size)
        assertEquals(slot.pseudonymHash, baselines.first().pseudonymHash)
    }

    @Test
    fun `detects rogue MCC MNC carrier shift and SIM swap hash mismatch`() = runBlocking {
        SimGuardManager.ensureInitializedSync(context)
        db.trustedSimBaselineDao().clearAll()
        db.simGuardEventDao().clearAll()

        val original = trustedSlot(carrier = "Econet ZW", mccMnc = "64804")
        SimGuardManager.lockCurrentSimBaseline(listOf(original))

        val rogueSlot = trustedSlot(carrier = "Rogue-IMSI-Cell", mccMnc = "00101")
        val state = SimGuardManager.evaluateCandidateSlots(listOf(rogueSlot))

        assertEquals("CRITICAL_BREACH", state.postureStatus)
        assertTrue(state.isHighRiskAlertActive)

        val events = db.simGuardEventDao().getRecentEventsList(20)
        assertTrue(events.any { it.anomalyType == "ROGUE_CARRIER_SHIFT" && it.severity == "CRITICAL" })
    }

    @Test
    fun `detects 2G weak cipher IMSI catcher downgrade and allows safe lockdown`() = runBlocking {
        SimGuardManager.ensureInitializedSync(context)
        db.trustedSimBaselineDao().clearAll()
        db.simGuardEventDao().clearAll()

        SimGuardManager.lockCurrentSimBaseline(listOf(trustedSlot()))
        SimGuardManager.toggleImsiCatcherShield(true)

        val downgraded = trustedSlot(
            networkType = TelephonyManager.NETWORK_TYPE_EDGE,
            radioGen = "2G GSM/EDGE (Weak Cipher)",
            is2g = true
        )
        val state = SimGuardManager.evaluateCandidateSlots(listOf(downgraded))
        assertTrue(state.isHighRiskAlertActive)
        val events = db.simGuardEventDao().getRecentEventsList(20)
        assertTrue(events.any { it.anomalyType == "IMSI_CATCHER_2G_DOWNGRADE" })

        val lockRes = SimGuardManager.setCellularLockdown(true)
        assertTrue(lockRes.success && lockRes.stateChanged)
        val lockAgain = SimGuardManager.setCellularLockdown(true)
        assertTrue(lockAgain.success && !lockAgain.stateChanged)
    }

    @Test
    fun `enforces POTRAZ Ch 12-07 minimization across DB and compliance JSON`() = runBlocking {
        SimGuardManager.ensureInitializedSync(context)
        db.trustedSimBaselineDao().clearAll()
        db.simGuardEventDao().clearAll()

        val rawMsisdn = "+263772528739"
        val rawIccid = "8926312345678901234"
        val rawImsi = "648011234567890"
        val piiLadenCarrier = "NetOne $rawMsisdn ICCID:$rawIccid IMSI:$rawImsi"

        val slot = trustedSlot(carrier = piiLadenCarrier, mccMnc = "64804")
        SimGuardManager.lockCurrentSimBaseline(listOf(slot))
        SimGuardManager.evaluateCandidateSlots(listOf(slot))

        val json = SimGuardManager.buildSanitizedSimGuardJson()
        assertFalse("Cleartext MSISDN must never appear in SIM Guard JSON", json.contains(rawMsisdn))
        assertFalse("Cleartext ICCID must never appear in SIM Guard JSON", json.contains(rawIccid))
        assertFalse("Cleartext IMSI must never appear in SIM Guard JSON", json.contains(rawImsi))

        val dbBaselines = db.trustedSimBaselineDao().getAllBaselinesList()
        assertFalse(dbBaselines.first().carrierName.contains(rawMsisdn))
        assertFalse(dbBaselines.first().carrierName.contains(rawIccid))
        assertFalse(dbBaselines.first().carrierName.contains(rawImsi))
    }

    @Test
    fun `background SIM guard listener lifecycle arms and disarms idempotently`() = runBlocking {
        SimGuardManager.startBackgroundMonitoring(context)
        val firstState = SimGuardManager.refreshAuditSync(context)
        assertTrue(firstState.isBackgroundListenersActive)

        SimGuardManager.stopBackgroundMonitoring()
        val stoppedState = SimGuardManager.uiState.value
        assertFalse(stoppedState.isBackgroundListenersActive)
    }

    @Test
    fun `mobile registration protocol stores zero raw phone digits under POTRAZ Ch 12-07`() = runBlocking {
        val rawPhone = "+263772528739"
        val res = com.example.service.MobileRegistrationProtocolEngine.registerByPhone(
            deviceDao = db.networkDeviceDao(),
            phoneNumber = rawPhone,
            ownerName = "Liberty Kondo",
            deviceLabel = "KK8"
        )
        assertTrue(res.isSuccess)
        val record = res.record!!
        assertFalse("Masked number must hide core MSISDN", record.maskedPhoneNumber.contains("772528"))
        assertFalse("Synthetic MAC key must not expose raw suffix", record.macAddress.contains("72528739"))
        assertTrue("Phone pseudonym must be SHA-256 hex digest", record.phonePseudonymHash.length == 64)

        val storedDevice = db.networkDeviceDao().getDeviceByMac(record.macAddress)
        assertTrue(storedDevice != null)
        assertFalse(storedDevice!!.customName.contains("772528"))
        assertTrue(com.example.service.MobileRegistrationProtocolEngine.isAuthorized(rawPhone))
    }
}
