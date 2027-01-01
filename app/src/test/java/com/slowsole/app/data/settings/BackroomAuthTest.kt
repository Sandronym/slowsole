package com.slowsole.app.data.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackroomAuthTest {
    @Test
    fun defaultBackroomCredentialIsAccepted() {
        assertTrue(
            BackroomAuth.verify(
                BackroomAuthStore.DEFAULT_USERNAME,
                BackroomAuthStore.DEFAULT_PASSWORD,
                BackroomAuth.DEFAULT_CREDENTIAL_HASH
            )
        )
    }

    @Test
    fun usernameMatchingIgnoresSurroundingSpacesAndCase() {
        assertTrue(
            BackroomAuth.verify(
                " ADMIN ",
                BackroomAuthStore.DEFAULT_PASSWORD,
                BackroomAuth.DEFAULT_CREDENTIAL_HASH
            )
        )
    }

    @Test
    fun incorrectCredentialsAreRejected() {
        assertFalse(
            BackroomAuth.verify(
                BackroomAuthStore.DEFAULT_USERNAME,
                "wrong-password",
                BackroomAuth.DEFAULT_CREDENTIAL_HASH
            )
        )
    }
}
