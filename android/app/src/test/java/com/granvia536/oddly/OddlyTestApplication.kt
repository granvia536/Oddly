package com.granvia536.oddly

import android.app.Application

/**
 * Lightweight application for Robolectric data-layer tests.
 *
 * The production OddlyApplication creates AppContainer and loads LiteRT-LM.
 * These tests do not need the native inference runtime.
 */
class OddlyTestApplication : Application()
