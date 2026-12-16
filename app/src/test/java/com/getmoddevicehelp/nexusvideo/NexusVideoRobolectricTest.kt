package com.getmoddevicehelp.nexusvideo

import android.content.Context
import android.view.View
import android.webkit.WebView
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.getmoddevicehelp.nexusvideo.data.local.NexusDatabase
import com.getmoddevicehelp.nexusvideo.data.local.StreamHistoryEntity
import com.getmoddevicehelp.nexusvideo.domain.model.StreamFormat
import com.getmoddevicehelp.nexusvideo.ui.main.MainActivity
import com.getmoddevicehelp.nexusvideo.ui.player.PlayerActivity
import com.getmoddevicehelp.nexusvideo.ui.widget.CurvedBottomNavView
import com.getmoddevicehelp.nexusvideo.ui.widget.ExpandableGlassSidebar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NexusVideoRobolectricTest {

    @Test
    fun `verify application id and app name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("com.getmoddevicehelp.nexusvideo", context.packageName)
        assertEquals("NEXUS VIDEO", context.getString(R.string.app_name))
    }

    @Test
    fun `room stream history dao inserts queries and deletes`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.streamHistoryDao()
            val entity = StreamHistoryEntity(
                url = "https://cdn.example.com/playlist.m3u8",
                title = "playlist.m3u8",
                formatName = "HLS_M3U8",
                lastPlayedAt = 42L
            )
            dao.upsert(entity)
            val list = dao.observeAll().first()
            assertEquals(1, list.size)
            assertEquals("playlist.m3u8", list.first().title)

            dao.deleteByUrl(entity.url)
            assertTrue(dao.observeAll().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `main activity launches and renders Paste and Play button`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val label = activity.findViewById<TextView>(R.id.tvPrimaryActionLabel)
        assertNotNull(label)
        assertEquals(activity.getString(R.string.action_paste_and_play), label.text.toString())

        val nav = activity.findViewById<CurvedBottomNavView>(R.id.curvedBottomNav)
        val sidebar = activity.findViewById<ExpandableGlassSidebar>(R.id.expandableSidebar)
        assertNotNull(nav)
        assertNotNull(sidebar)

        nav.findViewById<View>(R.id.navTabLocal).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sectionLocal).visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun `player activity renders loop toggle button and flips status`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = PlayerActivity.createIntent(
            context = context,
            url = "https://example.com/sample.mp4",
            title = "sample.mp4",
            format = StreamFormat.MP4
        )
        val controller = Robolectric.buildActivity(PlayerActivity::class.java, intent).setup()
        val activity = controller.get()

        val btnLoop = activity.findViewById<View>(R.id.btnLoopToggle)
        val tvLoopStatus = activity.findViewById<TextView>(R.id.tvLoopStatus)
        assertNotNull(btnLoop)
        assertNotNull(tvLoopStatus)
        assertEquals(activity.getString(R.string.player_loop_off), tvLoopStatus.text.toString())

        btnLoop.performClick()
        assertEquals(activity.getString(R.string.player_loop_on), tvLoopStatus.text.toString())

        controller.pause().stop().destroy()
    }

    @Test
    fun `room library dao persists folders subfolders and saved links`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.libraryDao()
            val parent = com.getmoddevicehelp.nexusvideo.data.local.SavedFolderEntity(
                id = "root_1",
                name = "Cinema",
                parentFolderId = null,
                treeUri = "",
                createdAt = 1L
            )
            val child = com.getmoddevicehelp.nexusvideo.data.local.SavedFolderEntity(
                id = "sub_1",
                name = "4K",
                parentFolderId = "root_1",
                treeUri = "",
                createdAt = 2L
            )
            val link = com.getmoddevicehelp.nexusvideo.data.local.SavedLinkEntity(
                id = "link_1",
                folderId = "sub_1",
                url = "https://cdn.example.com/movie.m3u8",
                title = "movie.m3u8",
                formatName = "HLS_M3U8",
                savedAt = 3L
            )
            dao.upsertFolder(parent)
            dao.upsertFolder(child)
            dao.upsertSavedLink(link)

            val folders = dao.observeFolders().first()
            val links = dao.observeSavedLinks().first()
            assertEquals(2, folders.size)
            assertEquals(1, links.size)
            assertEquals("sub_1", links.first().folderId)

            dao.deleteSavedLink("link_1")
            assertTrue(dao.observeSavedLinks().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `about and legal footer opens dialog and switches between privacy and mit license`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<View>(R.id.navTabLocal).performClick()
        val footer = activity.findViewById<View>(R.id.btnSidebarAboutLegal)
        assertNotNull(footer)
        footer.performClick()

        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)

        val brandWebView = dialog.findViewById<WebView>(R.id.webAboutBrand)
        val legalBody = dialog.findViewById<TextView>(R.id.tvLegalDocumentBody)
        assertNotNull(brandWebView)
        assertNotNull(legalBody)
        assertEquals(false, brandWebView.settings.javaScriptEnabled)
        assertTrue(legalBody.text.toString().contains("ZERO DATA COLLECTION"))

        dialog.findViewById<View>(R.id.tabMitLicense).performClick()
        assertTrue(legalBody.text.toString().contains("MIT License"))
        assertTrue(legalBody.text.toString().contains("Md Jubair (GETMODDEVICE)"))

        dialog.dismiss()
        controller.pause().stop().destroy()
    }
}
