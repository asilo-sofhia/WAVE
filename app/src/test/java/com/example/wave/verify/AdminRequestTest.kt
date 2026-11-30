package com.example.wave.verify

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** The request text the phone shares must be what backend wave_sign.py parse_admin_request reads (CONTRACT §6). */
class AdminRequestTest {

    private val spki = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair().public.encoded

    @Test
    fun makeHasExactlyTheFourFields() {
        val text = AdminRequest.make("  Ana Cruz ", "batstateu", spki)
        assertTrue(text.startsWith(AdminRequest.PREFIX))
        val body = text.removePrefix(AdminRequest.PREFIX)
        assertTrue("no padding", !body.contains('='))
        val o = JSONObject(String(Base64.getUrlDecoder().decode(body), Charsets.UTF_8))
        assertEquals(setOf("admin_name", "place_id", "admin_key_alg", "admin_public_key"), o.keys().asSequence().toSet())
        assertEquals("Ana Cruz", o.getString("admin_name"))
        assertEquals("batstateu", o.getString("place_id"))
        assertEquals("ES256", o.getString("admin_key_alg"))
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(spki), o.getString("admin_public_key"))
    }

    @Test
    fun problems() {
        for (name in listOf("", "   ", "a".repeat(65))) assertNotNull(name, AdminRequest.problem(name, "batstateu"))
        for (place in listOf("BatStateU", "-x", "a".repeat(33), "", "bat state")) {
            assertNotNull(place, AdminRequest.problem("Ana", place))
        }
        assertNull(AdminRequest.problem("a".repeat(64), "batstateu"))
        assertNull(AdminRequest.problem("Ana Cruz", "sm-mall-2"))
        // Length is in characters (code points), like Python's len(): 64 emoji are fine.
        assertNull(AdminRequest.problem("😀".repeat(64), "batstateu"))
    }

    @Test
    fun makeRefusesBadInput() {
        assertThrows(IllegalArgumentException::class.java) { AdminRequest.make("", "batstateu", spki) }
        assertThrows(IllegalArgumentException::class.java) { AdminRequest.make("Ana", "Bad", spki) }
    }

    /** Same id as backend server/admin_requests.py request_id_for, for a request made by wave_sign.py (CONTRACT §4). */
    @Test
    fun requestIdMatchesTheServer() {
        val fromPython = "WAVEREQ:1:eyJhZG1pbl9rZXlfYWxnIjoiRVMyNTYiLCJhZG1pbl9uYW1lIjoiQW5hIENydXoiLCJhZG1pbl9wdWJsaWNfa2V5IjoiTUZrd0V3WUhLb1pJemowQ0FRWUlLb1pJemowREFRY0RRZ0FFLTFBNGp5bEpqUXFUclNYc1REUURlNTA4dzh5a2VINjJfdHEtS3pBRDZzaWZkMlhLbldLSTV2OXpUMXpRanpwWkljOVVzaHV6bUxVS3dOSlhmNkIwY2ciLCJwbGFjZV9pZCI6ImJhdHN0YXRldSJ9"
        assertEquals("140983b6c2cb674ec9f2d6e7fb9432a3", AdminRequest.requestId(fromPython))
        // Our own requests get a 32-hex id too, and the same key always gives the same id.
        val mine = AdminRequest.make("Ana", "batstateu", spki)
        assertEquals(AdminRequest.requestId(mine), AdminRequest.requestId(AdminRequest.make("Someone else", "other", spki)))
        assertTrue(Regex("^[0-9a-f]{32}$").matches(AdminRequest.requestId(mine)))
        assertThrows(IllegalArgumentException::class.java) { AdminRequest.requestId("hello") }
    }
}
