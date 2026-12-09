package com.shilapi.xcertplay

import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.shilapi.xcertplay.host.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "en")
class DiagnosticExportUiTest {
    @Test fun longReportViewerOnlyDisplaysOnePageAndCanNavigate() {
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        try {
            val report = "first page\n" + "audio line\n".repeat(10000) + "last page"
            ReflectionHelpers.callInstanceMethod<Unit>(activity, "showDiagnosticReport",
                ReflectionHelpers.ClassParameter.from(String::class.java, report))
            shadowOf(Looper.getMainLooper()).idle()
            val viewer = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
            fun preview() = descendants(viewer.window!!.decorView).filterIsInstance<TextView>().single { it.isTextSelectable }
            assertTrue(preview().text.startsWith("first page"))
            assertTrue(preview().text.length <= 4000)
            assertFalse(viewer.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).isEnabled)
            viewer.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick()
            assertFalse(preview().text.startsWith("first page"))
            assertTrue(viewer.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).isEnabled)
            viewer.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
            assertTrue(preview().text.startsWith("first page"))
            viewer.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun missingPickerSavesAReportAndProvidesSelectableTextInsideDiPlay() {
        val controller = Robolectric.buildActivity(DiPlayActivity::class.java).setup()
        val activity = controller.get()
        val context = activity.applicationContext
        val authority = "${context.packageName}.diagnostic-reports"
        val info = context.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA)!!
        ShadowContentResolver.registerProviderInternal(authority, DiagnosticReportProvider().apply { attachInfo(context, info) })
        try {
            ReflectionHelpers.callInstanceMethod<Unit>(activity, "chooseReportDestination")
            val deadline = System.nanoTime() + 30_000_000_000L
            fun savedDialogVisible(): Boolean = ShadowAlertDialog.getLatestAlertDialog()?.let { dialog ->
                descendants(dialog.window!!.decorView).filterIsInstance<TextView>()
                    .any { it.text == activity.getString(R.string.diagnostic_report_saved_in_app) }
            } ?: false
            while (!savedDialogVisible() && System.nanoTime() < deadline) {
                Thread.sleep(20)
                shadowOf(Looper.getMainLooper()).idle()
            }
            val saved = requireNotNull(ShadowAlertDialog.getLatestAlertDialog())
            assertTrue(descendants(saved.window!!.decorView).filterIsInstance<TextView>().joinToString { it.text },
                descendants(saved.window!!.decorView).filterIsInstance<TextView>()
                .any { it.text == activity.getString(R.string.diagnostic_report_saved_in_app) })
            saved.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val viewer = ShadowAlertDialog.getLatestAlertDialog()
            assertTrue(descendants(viewer.window!!.decorView).filterIsInstance<TextView>()
                .any { it.isTextSelectable && it.text.contains("Android 9 / API 28") })
            viewer.dismiss()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
