package app.biohacker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import app.biohacker.domain.Bag
import app.biohacker.domain.Mark
import app.biohacker.domain.State
import app.biohacker.domain.Status
import app.biohacker.domain.Trial
import app.biohacker.widget.TrialsWidget
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The trials widget drawn as the launcher would (#1), to look at: build/widget.png. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderWidget {
    @Test fun trialsWidget() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val co = c.container
        val today = co.repo.today()
        val mods = co.catalog.all.take(4).map { it.id }
        val trials = listOf(
            Trial(1, mods[0], today - 4, 14, Status.RUN),
            Trial(2, mods[1], today - 10, 14, Status.RUN),
            Trial(3, mods[2], today - 14, 14, Status.RUN),
        )
        val s = State(emptyList(), listOf(Mark(today, mods[1])), trials, Bag())
        val host = FrameLayout(c)
        val view: View = TrialsWidget.views(c, s).apply(c, host)
        // the list is filled by the launcher through the service; here the rows go in by hand
        val list = view.findViewById<android.widget.ListView>(R.id.widget_rows)
        val rows = TrialsWidget.rows(c, s).map { (t, m) -> TrialsWidget.row(c, s, t, m).apply(c, list) }
        list.adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(p: Int) = rows[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, v: View?, parent: android.view.ViewGroup) = rows[p]
        }
        val w = 1000; val h = 500
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(0xFF556677.toInt()); view.draw(this) }
        val f = File("build/widget.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 0)
    }
}
