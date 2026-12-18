package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.render.Framebuffer

/** Mode-13h screen, the 64,000-byte back buffer (`ov1:B356`) and the DAC; `target` is switched by `017f:680F`. */
class Display {
    val screen = Framebuffer()
    val back = Framebuffer()
    val dac = VgaDac.biosDefault()
    var target: Framebuffer = screen
}
