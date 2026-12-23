package com.niyantra.app

import org.junit.Assert.*
import org.junit.Test

class AdminPinTest {
    @Test fun rightPinMatchesAndWrongDoesNot() {
        val stored = AdminPin.create("4821")
        assertTrue(AdminPin.matches("4821", stored))
        assertFalse(AdminPin.matches("4822", stored))
        assertFalse(AdminPin.matches("", stored))
    }

    @Test fun storedValueHidesPinAndIsSalted() {
        val stored = AdminPin.create("48214821")
        assertFalse(stored.contains("48214821"))
        assertNotEquals(stored, AdminPin.create("48214821"))
    }

    @Test fun pinRules() {
        listOf("1234", "12345678").forEach { assertTrue(AdminPin.isValid(it)) }
        listOf("123", "123456789", "12a4", "").forEach { assertFalse(AdminPin.isValid(it)) }
    }
}
