package com.sillage.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp

@Composable
internal fun LegalScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back to settings") }
        Text("Legal information", style = MaterialTheme.typography.headlineSmall)
        Text(
            buildAnnotatedString {
                append("Map data: ")
                withLink(LinkAnnotation.Url("https://www.openstreetmap.org/copyright")) {
                    append("© OpenStreetMap contributors")
                }
                append(", available under the Open Database License (ODbL).")
            },
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            buildAnnotatedString {
                append("Map tiles: ")
                withLink(LinkAnnotation.Url("https://openmaptiles.org/")) { append("© OpenMapTiles") }
                append(". Map hosting: ")
                withLink(LinkAnnotation.Url("https://openfreemap.org/")) { append("OpenFreeMap") }
                append(".")
            },
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            buildAnnotatedString {
                append("Nautical marks: ")
                withLink(LinkAnnotation.Url("https://openseamap.org/index.php?id=faq&L=1")) {
                    append("© OpenSeaMap")
                }
                append(". OpenSeaMap data is available under the ODbL; chart tiles are licensed under ")
                withLink(LinkAnnotation.Url("https://creativecommons.org/licenses/by-sa/2.0/")) {
                    append("CC BY-SA 2.0")
                }
                append(".")
            },
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            "Map requests disclose the viewed area to the map providers.",
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            "Charts and marks may be missing or outdated. This app does not replace mandatory safety equipment.",
            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)
        )
    }
}
