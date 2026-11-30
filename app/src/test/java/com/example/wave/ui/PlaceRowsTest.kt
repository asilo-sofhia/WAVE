package com.example.wave.ui

import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.RegistryDraftStore
import com.example.wave.data.admin.SavedPlace
import com.example.wave.data.admin.SavedPlacesState
import com.example.wave.ui.screens.tools.PlaceRow
import com.example.wave.ui.screens.tools.adminListFor
import com.example.wave.ui.screens.tools.placeHeader
import com.example.wave.ui.screens.tools.placeRows
import com.example.wave.verify.AdminCertificate
import com.example.wave.verify.CertResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File
import java.time.Instant

class PlaceRowsTest {
    private val cert = AdminCertificate(
        "0123456789abcdef", "b", "Place B", "Ana", "", Instant.EPOCH, Instant.EPOCH.plusSeconds(60), "r",
    )
    private val waiting = AdminStatus.Requested("Sofhia", "universe2", "req")
    private val ready = AdminStatus.Enrolled(cert, CertResult.VALID)
    private val expired = AdminStatus.Enrolled(cert, CertResult.EXPIRED)

    @Test
    fun rowsAndHeadersNameThePlaceAndItsStatus() {
        val rows = placeRows(SavedPlacesState(listOf(SavedPlace("universe2", waiting), SavedPlace("b", ready)), "universe2"))
        assertEquals(
            listOf(
                PlaceRow("universe2", "Sofhia · universe2", "Waiting for ID card", ready = false, loggedIn = true),
                PlaceRow("b", "Ana · Place B", "Ready", ready = true, loggedIn = false),
            ),
            rows,
        )
        assertEquals("universe2 · Waiting for ID card", placeHeader(waiting))
        assertEquals("Admin · Place B", placeHeader(ready))
        assertEquals("Place B · Expired", placeHeader(expired))
        assertNull(placeHeader(AdminStatus.NotStarted))
    }

    @Test
    fun withoutALoggedInPlaceOnlyDebugBuildsGetAList() {
        val scratch = RegistryDraftStore(File("unused"))
        assertSame(scratch, adminListFor(null, scratch, debug = true))
        assertNull(adminListFor(null, scratch, debug = false))
    }
}
