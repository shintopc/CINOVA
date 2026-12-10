package com.shintopc.cinova.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.shintopc.cinova.desktop.state.DesktopPlaybackController
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import java.io.File
import javax.swing.JFileChooser

/** Development harness for the shared embedded playback surface and configurable local MP4 regression. */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "CINOVA Native Player Test") {
        PlayerTestScreen()
    }
}

@Composable
fun PlayerTestScreen() {
    val playback = remember { DesktopPlaybackController() }
    var path by remember {
        mutableStateOf(System.getProperty("player.test.file") ?:
            File(System.getProperty("user.dir"), "../CINOVA-Test/sample.mp4").absoluteFile.normalize().path)
    }
    var openPath by remember {
        mutableStateOf(
            if (System.getProperty("player.test.autostart")?.toBoolean() == true) path else null
        )
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0C0D10)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Native libmpv embedded playback", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(value = path, onValueChange = { path = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Local media file") })
            Button(onClick = {
                val chooser = JFileChooser().apply { isAcceptAllFileFilterUsed = true }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) path = chooser.selectedFile.absolutePath
            }) { Text("Browse") }
            Button(onClick = { openPath = path.trim() }) { Text("Open / Reopen") }
        }
        Text("DLL: ${System.getProperty("mpv.library.path") ?: System.getenv("MPV_LIBRARY_PATH") ?: "mpv from PATH"}", color = Color.Gray)
        openPath?.let { filePath ->
            DesktopPlayerPane(
                controller = playback,
                request = PlaybackRequest(filePath),
                metadata = PlaybackMetadata(title = File(filePath).name, subtitle = "Local regression", contentType = "Local video"),
                onClose = { openPath = null },
            )
        }
    }
}
