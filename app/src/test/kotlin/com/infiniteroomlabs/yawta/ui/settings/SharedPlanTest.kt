package com.infiniteroomlabs.yawta.ui.settings

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What an incoming intent may ask of the import flow: any app can send it, so it is untrusted. */
@RunWith(AndroidJUnit4::class)
class SharedPlanTest {
    private fun share(
        stream: Parcelable?,
        action: String = Intent.ACTION_SEND,
        type: String = "application/json",
    ): Intent =
        Intent(action).apply {
            this.type = type
            if (stream != null) putExtra(Intent.EXTRA_STREAM, stream)
        }

    // What the package manager would answer for an authority: the providers that exist.
    private val providers =
        mapOf(
            "com.example.files" to "com.example",
            "${OWN}x.files" to "${OWN}x",
            "${OWN}other" to "${OWN}other",
            "alias.of.own.provider" to OWN,
            "$OWN.androidx-startup" to OWN,
        )

    private fun shared(intent: Intent?): SharedPlan = sharedPlanOf(intent, OWN) { providers[it] }

    @Test
    fun happy_a_share_of_a_content_uri_is_a_file_to_import() {
        val uri = Uri.parse("content://com.example.files/doc/1")

        assertEquals(SharedPlan.File(uri), shared(share(uri)))
    }

    @Test
    fun happy_the_declared_type_does_not_matter() {
        val uri = Uri.parse("content://com.example.files/doc/1")

        for (type in listOf("application/json", "text/json", "application/octet-stream", "text/plain", "image/png")) {
            assertEquals(type, SharedPlan.File(uri), shared(share(uri, type = type)))
        }
    }

    @Test
    fun sad_no_intent_and_other_actions_are_not_for_the_import() {
        assertEquals(SharedPlan.None, shared(null))
        assertEquals(SharedPlan.None, shared(Intent(Intent.ACTION_MAIN)))
        assertEquals(
            SharedPlan.None,
            shared(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.example.files/doc/1"))),
        )
        assertEquals(SharedPlan.None, shared(Intent(Intent.ACTION_SEND_MULTIPLE)))
    }

    @Test
    fun sad_a_share_without_a_file_is_unusable_and_says_so() {
        assertEquals(SharedPlan.Unusable, shared(share(null)))
        assertEquals(SharedPlan.Unusable, shared(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "{}")))
    }

    @Test
    fun raging_a_uri_that_is_not_a_content_uri_is_unusable() {
        val hostile =
            listOf(
                "file:///data/data/com.infiniteroomlabs.yawta/files/plan/active.json",
                "file:///sdcard/plan.json",
                "android.resource://com.example/raw/plan",
                "http://example.com/plan.json",
                "https://example.com/plan.json",
                "intent:#Intent;end",
                "/sdcard/plan.json",
                "CONTENT://com.example.files/doc/1",
                "content:",
                "content:///no-authority",
            )
        for (text in hostile) {
            assertEquals(text, SharedPlan.Unusable, shared(share(Uri.parse(text))))
        }
    }

    @Test
    fun raging_a_uri_that_points_at_the_apps_own_authority_is_unusable() {
        val own =
            listOf(
                "content://$OWN/anything",
                "content://$OWN.androidx-startup/x",
                "content://${OWN.uppercase()}.fileprovider/x",
                "content://$OWN.provider/files/plan/active.json",
            )
        for (text in own) {
            assertEquals(text, SharedPlan.Unusable, shared(share(Uri.parse(text))))
        }
    }

    @Test
    fun raging_an_authority_with_user_information_is_unusable_whatever_it_names() {
        val hostile =
            listOf(
                "content://x@$OWN.something/doc",
                "content://com.example.files@$OWN.provider/doc",
                "content://user:secret@com.example.files/doc",
                "content://com.example.files@com.example.files/doc",
                "content://$OWN@com.example.files/doc",
                "content://@com.example.files/doc",
            )
        for (text in hostile) {
            assertEquals(text, SharedPlan.Unusable, shared(share(Uri.parse(text))))
        }
    }

    @Test
    fun raging_an_authority_that_resolves_to_no_provider_is_unusable() {
        assertEquals(SharedPlan.Unusable, shared(share(Uri.parse("content://nobody.serves.this/doc"))))
    }

    @Test
    fun raging_a_provider_of_the_app_under_an_authority_that_does_not_look_like_it_is_unusable() {
        assertEquals(SharedPlan.Unusable, shared(share(Uri.parse("content://alias.of.own.provider/doc"))))
    }

    @Test
    fun edge_an_authority_in_another_case_still_resolves_by_its_own_text() {
        // Authorities are matched as written; a different case names no provider.
        assertEquals(SharedPlan.Unusable, shared(share(Uri.parse("content://COM.EXAMPLE.FILES/doc"))))
        assertEquals(SharedPlan.Unusable, shared(share(Uri.parse("content://${OWN.uppercase()}/doc"))))
    }

    @Test
    fun edge_the_name_of_another_app_that_only_starts_like_this_one_is_another_app() {
        val uri = Uri.parse("content://${OWN}other/doc")

        assertEquals(SharedPlan.File(uri), shared(share(uri)))
    }

    @Test
    fun edge_an_authority_that_only_begins_like_the_apps_package_is_another_app() {
        val uri = Uri.parse("content://${OWN}x.files/doc/1")

        assertEquals(SharedPlan.File(uri), shared(share(uri)))
    }

    @Test
    fun edge_a_path_that_tries_to_leave_its_directory_is_still_just_a_uri_to_open() {
        // The display name and the path are never used to build a file name; the URI is only
        // opened through the resolver, which the provider answers for.
        val uri = Uri.parse("content://com.example.files/..%2F..%2Ffiles%2Fplan%2Factive.json")

        assertEquals(SharedPlan.File(uri), shared(share(uri)))
    }

    @Test
    fun raging_an_intent_the_system_re_delivers_from_the_recents_list_is_not_handled_again() {
        val uri = Uri.parse("content://com.example.files/doc/1")
        val again = share(uri).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertEquals(SharedPlan.None, shared(again))
    }

    @Test
    fun raging_a_stream_extra_of_the_wrong_kind_is_unusable() {
        val wrong = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, "content://com.example.files/doc/1")
        val bundle = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Bundle())

        assertEquals(SharedPlan.Unusable, shared(wrong))
        assertEquals(SharedPlan.Unusable, shared(bundle))
        assertEquals(SharedPlan.Unusable, shared(share(Intent(Intent.ACTION_VIEW))))
    }

    @Test
    fun raging_an_extra_that_cannot_be_unparcelled_is_unusable_not_a_crash() {
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Unreadable())

        assertEquals(SharedPlan.Unusable, shared(roundTripped(intent)))
    }

    @Test
    fun corner_grant_flags_extras_and_clip_data_do_not_change_what_is_read() {
        val uri = Uri.parse("content://com.example.files/doc/1")
        val decorated =
            share(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .putExtra("android.intent.extra.SOMETHING", "else")
                .putExtra(Intent.EXTRA_TEXT, "content://other.app/doc/2")

        assertEquals(SharedPlan.File(uri), shared(decorated))
    }

    @Test
    fun raging_a_stream_that_is_not_what_the_clip_data_grants_is_unusable() {
        val granted = Uri.parse("content://com.example.files/granted")
        val other = Uri.parse("content://com.example.files/not-granted")
        val split = share(other).apply { clipData = ClipData.newRawUri("", granted) }

        assertEquals(SharedPlan.Unusable, shared(split))
    }

    @Test
    fun happy_a_stream_that_is_the_first_clip_item_is_read() {
        val uri = Uri.parse("content://com.example.files/doc/1")
        val same = share(uri).apply { clipData = ClipData.newRawUri("", uri) }

        assertEquals(SharedPlan.File(uri), shared(same))
    }

    @Test
    fun raging_the_picker_goes_through_the_same_check_as_a_share() {
        val own = Uri.fromFile(java.io.File("/data/data/$OWN/files/plan/active.json"))
        val good = Uri.parse("content://com.example.files/doc/1")

        assertFalse(isAcceptableSource(own, OWN) { providers[it] })
        assertFalse(isAcceptableSource(Uri.parse("content://0@com.example.files/doc/1"), OWN) { providers[it] })
        assertFalse(isAcceptableSource(Uri.parse("content://$OWN.androidx-startup/x"), OWN) { providers[it] })
        assertTrue(isAcceptableSource(good, OWN) { providers[it] })
    }

    /** An intent after a trip through a parcel, where a class the app cannot load is left unread. */
    private fun roundTripped(intent: Intent): Intent {
        val parcel = Parcel.obtain()
        try {
            intent.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return Intent.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    /** A parcelable class that does not exist in the app's class loader once unparcelled elsewhere. */
    private class Unreadable : Parcelable {
        override fun describeContents(): Int = 0

        override fun writeToParcel(
            dest: Parcel,
            flags: Int,
        ) = Unit
    }

    private companion object {
        const val OWN = "com.infiniteroomlabs.yawta"
    }
}
