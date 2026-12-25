package id.situs.fshare

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTest {
    private fun file(id: String, at: String, name: String = "$id.txt") = SharedFile(id, name, 1, Instant.parse(at), null)

    @Test fun `reads the server's list`() {
        val listed = parseListed(
            """{"path":[{"id":"f","name":"Photos","size":0,"addedAt":"2026-12-23T06:57:38Z","isFolder":true}],"folders":[],"files":[{"id":"a","name":"x.mp4","size":42770684,"addedAt":"2026-12-23T06:57:38.254863989Z","previewType":"video/mp4"},
                {"id":"b","name":"y.mov","size":0,"addedAt":"2026-12-23T06:56:55Z"},{"id":"c","name":"z","size":1,"addedAt":"2026-12-23T06:56:55Z","previewType":"application/pdf","folder":"f","trashedAt":"2026-12-24T06:56:55Z"}]}""",
        )
        val files = listed.files
        assertTrue(listed.path.single().isFolder)
        assertEquals(listOf(null, null, "f"), files.map { it.folder })
        assertEquals(listOf(false, false, true), files.map { it.inTrash })
        assertEquals(listOf(Kind.VIDEO, Kind.OTHER, Kind.PDF), files.map { it.kind })
        assertEquals(42770684L, files[0].size)
        assertNull(files[1].previewType)
    }

    @Test fun `days are the phone's days, and their names come after their files`() {
        val files = listOf(file("a", "2026-12-24T18:00:00Z"), file("b", "2026-12-24T16:00:00Z"), file("c", "2026-12-20T00:00:00Z"))
        val rows = timeline(files, "", LocalDate.of(2026, 12, 25), ZoneId.of("Asia/Jakarta"), Locale.ENGLISH) // 01:00 on the 25th, 23:00 on the 24th
        assertEquals(listOf("a", "Today", "b", "Yesterday", "c", "Dec 20, 2026"), rows.map { if (it is Row.Item) it.file.id else (it as Row.Day).label })
        assertEquals(listOf("b", "Yesterday"), timeline(files, " B.TX ", LocalDate.of(2026, 12, 25), ZoneId.of("Asia/Jakarta"), Locale.ENGLISH).map { if (it is Row.Item) it.file.id else (it as Row.Day).label })
    }

    @Test fun `voice recordings are known by their folder`() {
        for (path in listOf("/storage/emulated/0/Recordings/Voice Recorder/a.mp3", "/storage/emulated/0/MIUI/sound_recorder/a.mp3", "/storage/emulated/0/Recordings/a.m4a")) assertTrue(path, isVoiceRecording(path))
        for (path in listOf("/storage/emulated/0/Music/recordings.mp3", "/storage/emulated/0/Recordings/Call/a.mp3", "/storage/emulated/0/MIUI/sound_recorder/call_rec/a.mp3")) assertTrue(path, !isVoiceRecording(path))
    }

    @Test fun `only the camera and screenshots are synced`() {
        val root = "/storage/emulated/0"
        for (path in listOf("$root/DCIM/Camera/a.jpg", "$root/DCIM/Screenshots/a.jpg", "$root/Pictures/Screenshots/a.png", "/storage/1234-5678/DCIM/Camera/a.mp4")) assertTrue(path, isOwnPhoto(path))
        for (path in listOf("$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/a.jpg", "$root/DCIM/Facebook/a.jpg", "$root/Pictures/Instagram/a.jpg", "$root/Download/camera.jpg", "$root/DCIM/ScreenRecorder/a.mp4")) assertTrue(path, !isOwnPhoto(path))
    }

    @Test fun `sizes and lengths`() {
        assertEquals(listOf("0 B", "1,023 B", "1 KB", "40.8 MB", "2,048 TB"), listOf(0, 1023, 1024, 42770684, 2048L shl 40).map { sizeLabel(it.toLong(), Locale.ENGLISH) })
        assertEquals(listOf("0:05", "12:05", "1:00:00"), listOf(5_900L, 725_000, 3_600_000).map(::durationLabel))
    }

    @Test fun `names the server takes`() {
        assertEquals("a_b_c.txt", uploadName("a/b\\c.txt"))
        assertEquals("Shared file", uploadName(null))
        assertEquals("Shared file", uploadName("  "))
        val long = uploadName("😀".repeat(200) + ".jpeg")
        assertTrue(long.toByteArray().size in 505..512)
        assertTrue(long.endsWith("😀.jpeg"))
        assertEquals("what_ 1_2.txt", saveName("what? 1:2.txt"))
        assertEquals("file", saveName(".."))
    }

    @Test fun `server addresses`() {
        assertEquals(DEFAULT_SERVER, serverAddress(" mf-asus.local "))
        assertEquals("http://192.168.1.5:3004", serverAddress("192.168.1.5"))
        assertEquals("http://192.168.1.5:80", serverAddress("http://192.168.1.5:80/"))
        assertEquals("https://files.example.com", serverAddress("https://Files.example.com"))
        for (bad in listOf("", "two words", "http://", "host:99999", "ftp://host/x", "host/path")) assertNull(bad, serverAddress(bad))
        assertEquals("mf-asus", serverName(DEFAULT_SERVER))
        assertEquals("192.168.1.5", serverName("http://192.168.1.5:3004"))
    }

    @Test
    fun peopleComeWithTheirFace() {
        val people = parsePeople("""[{"id":"a","name":"Ani","count":4,"face":"/face/f/0"},{"id":"b","name":"","count":3,"face":"/face/g/1"}]""")
        assertEquals(listOf(Person("a", "Ani", 4, "/face/f/0"), Person("b", "", 3, "/face/g/1")), people)
    }

    @Test fun `a login has a secret of its own`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SignIn.challenge("abc"))
        assertTrue(SignIn.random().matches(Regex("[0-9a-f]{64}")) && SignIn.random() != SignIn.random())
    }

    @Test fun `through the tunnel everything needs a login`() {
        assertEquals(listOf(false, true, true, true), listOf(Api(DEFAULT_SERVER), Api(DEFAULT_SERVER, true), Api(TUNNEL), Api(TUNNEL, true)).map { it.needsLogin })
        assertEquals(emptyMap<String, String>(), Api(DEFAULT_SERVER, token = "ani.1").headers)
        assertEquals(mapOf("Authorization" to "Bearer ani.1"), Api(TUNNEL, token = "ani.1").headers)
    }
}
