package com.traveldna.app.trip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIPasteboard

@Composable
internal actual fun rememberCopyInvitation(): (String) -> Unit = remember {
    { code: String -> UIPasteboard.generalPasteboard.string = code }
}
