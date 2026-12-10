package com.audiobook.reader.ui

import androidx.compose.runtime.Composable
import app.ownapps.studio.Accent
import app.ownapps.studio.StudioTheme

/** OwnApps studio theme with Auto Book's accent (ink blue) and the reading serif for book text. */
@Composable
fun AudiobookTheme(content: @Composable () -> Unit) = StudioTheme(Accent.Ink, serifBody = true, content = content)
