package dev.weft.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun CameraControl(modifier: Modifier, label: String, onCapture: () -> Unit, fallback: @Composable () -> Unit) = fallback()

@Composable
internal actual fun BiometricControl(modifier: Modifier, label: String, onVerified: () -> Unit, fallback: @Composable () -> Unit) = fallback()

@Composable
internal actual fun BarcodeControl(modifier: Modifier, label: String, onScan: (String) -> Unit, fallback: @Composable () -> Unit) = fallback()
