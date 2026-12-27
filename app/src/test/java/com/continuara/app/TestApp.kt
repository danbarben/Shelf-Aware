package com.continuara.app

/** La app sin actualización automática: las pruebas no dependen de la red. */
class TestApp : App() { override val autoUpdate get() = false }
