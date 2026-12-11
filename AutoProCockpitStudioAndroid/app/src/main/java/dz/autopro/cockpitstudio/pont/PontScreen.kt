package dz.autopro.cockpitstudio.pont

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import dz.autopro.cockpitstudio.R

private val PontDarkColors = darkColorScheme(
    primary = Color(0xFF22D3EE),
    background = Color(0xFF070B12),
    surface = Color(0xFF0F172A),
    onBackground = Color(0xFFE2E8F0),
    onSurface = Color(0xFFE2E8F0),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PontScreen(onBack: () -> Unit) {
    MaterialTheme(colorScheme = PontDarkColors) {
        Scaffold(
            containerColor = PontDarkColors.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(text = stringResource(id = R.string.pont_nav_assistant))
                    },
                    navigationIcon = {
                        TextButton(onClick = onBack) {
                            Text(
                                text = stringResource(id = R.string.pont_common_back),
                                color = PontDarkColors.primary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PontDarkColors.surface,
                        titleContentColor = PontDarkColors.onSurface,
                    ),
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        }
    }
}
