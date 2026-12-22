package dev.weft.test

import kotlinx.coroutines.test.TestResult

internal actual fun whenReady(test: () -> TestResult): TestResult = test()
