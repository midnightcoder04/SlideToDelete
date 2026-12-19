package app.slidetodelete.data.access

import app.slidetodelete.data.access.MediaPermissions.ACCESS_MEDIA_LOCATION
import app.slidetodelete.data.access.MediaPermissions.READ_EXTERNAL_STORAGE
import app.slidetodelete.data.access.MediaPermissions.READ_MEDIA_IMAGES
import app.slidetodelete.data.access.MediaPermissions.READ_MEDIA_VIDEO
import app.slidetodelete.data.access.MediaPermissions.READ_MEDIA_VISUAL_USER_SELECTED
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPermissionsTest {

    private fun resolve(
        sdk: Int,
        granted: Set<String> = emptySet(),
        requested: Boolean = false,
        rationale: Set<String>? = emptySet(),
    ) = MediaPermissions.resolve(
        sdkInt = sdk,
        isGranted = { it in granted },
        requestedBefore = requested,
        shouldShowRationale = rationale?.let { r -> { p: String -> p in r } },
    )

    @Test fun audioPermissionPerVersionAndStatus() {
        assertArrayEquals(arrayOf(READ_EXTERNAL_STORAGE), MediaPermissions.audioPermissions(32))
        assertArrayEquals(arrayOf(MediaPermissions.READ_MEDIA_AUDIO), MediaPermissions.audioPermissions(33))
        fun audio(granted: Set<String>, requested: Boolean, rationale: Set<String>?) = MediaPermissions.resolveAudio(
            33, { it in granted }, requested, rationale?.let { r -> { p: String -> p in r } },
        )
        assertEquals(AccessStatus.GRANTED, audio(setOf(MediaPermissions.READ_MEDIA_AUDIO), false, null))
        assertEquals(AccessStatus.NOT_REQUESTED, audio(emptySet(), false, emptySet()))
        assertEquals(AccessStatus.DENIED, audio(emptySet(), true, setOf(MediaPermissions.READ_MEDIA_AUDIO)))
        assertEquals(AccessStatus.PERMANENTLY_DENIED, audio(emptySet(), true, emptySet()))
        // Photo and video access never implies audio on 13+.
        assertEquals(AccessStatus.NOT_REQUESTED, audio(setOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO), false, emptySet()))
    }

    @Test fun requestsLegacyPermissionOnAndroid11And12() {
        assertArrayEquals(arrayOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION), MediaPermissions.permissionsToRequest(30))
        assertArrayEquals(arrayOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION), MediaPermissions.permissionsToRequest(32))
    }

    @Test fun requestsMediaPermissionsOnAndroid13() {
        assertArrayEquals(arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION), MediaPermissions.permissionsToRequest(33))
    }

    @Test fun requestsUserSelectedTooOnAndroid14Plus() {
        val expected = arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION)
        assertArrayEquals(expected, MediaPermissions.permissionsToRequest(34))
        assertArrayEquals(expected, MediaPermissions.permissionsToRequest(36))
    }

    @Test fun grantedWhenAllFullPermissionsGranted() {
        assertEquals(AccessStatus.GRANTED, resolve(30, setOf(READ_EXTERNAL_STORAGE)))
        assertEquals(AccessStatus.GRANTED, resolve(33, setOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)))
        assertEquals(
            AccessStatus.GRANTED,
            resolve(34, setOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)),
        )
    }

    @Test fun legacyPermissionIsIgnoredOnAndroid13Plus() {
        assertEquals(AccessStatus.NOT_REQUESTED, resolve(33, setOf(READ_EXTERNAL_STORAGE)))
    }

    @Test fun userSelectedOnlyIsPartialOnAndroid14() {
        assertEquals(AccessStatus.PARTIAL, resolve(34, setOf(READ_MEDIA_VISUAL_USER_SELECTED), requested = true))
    }

    @Test fun userSelectedIsIgnoredBelowAndroid14() {
        assertEquals(AccessStatus.NOT_REQUESTED, resolve(33, setOf(READ_MEDIA_VISUAL_USER_SELECTED)))
    }

    @Test fun onlyImagesGrantedIsPartial() {
        assertEquals(AccessStatus.PARTIAL, resolve(33, setOf(READ_MEDIA_IMAGES), requested = true))
    }

    @Test fun notRequestedBeforeFirstAsk() {
        assertEquals(AccessStatus.NOT_REQUESTED, resolve(34))
    }

    @Test fun deniedWhileRationaleShown() {
        assertEquals(AccessStatus.DENIED, resolve(34, requested = true, rationale = setOf(READ_MEDIA_IMAGES)))
    }

    @Test fun permanentlyDeniedWhenNoRationaleAfterAsking() {
        assertEquals(AccessStatus.PERMANENTLY_DENIED, resolve(34, requested = true, rationale = emptySet()))
        assertEquals(AccessStatus.PERMANENTLY_DENIED, resolve(30, requested = true, rationale = emptySet()))
    }

    @Test fun deniedWithoutActivityCannotClaimPermanent() {
        assertEquals(AccessStatus.DENIED, resolve(34, requested = true, rationale = null))
    }

    @Test fun hasAccessOnlyForGrantedOrPartial() {
        val withAccess = AccessStatus.entries.filter { it.hasAccess }.toSet()
        assertEquals(setOf(AccessStatus.GRANTED, AccessStatus.PARTIAL), withAccess)
    }

    @Test fun unknownStateReportsUnavailable() {
        assertEquals(AccessStatus.UNAVAILABLE, AccessState.Unknown[AccessTier.ALL_FILES])
    }
}
