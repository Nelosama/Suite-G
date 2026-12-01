package com.suiteg.app

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.suiteg.app.lector.EstadoLectorUi
import com.suiteg.app.pedal.aEventoTecla
import com.suiteg.navegacion.FaseLector
import com.suiteg.navegacion.entrada.Accion
import com.suiteg.navegacion.entrada.ClaveTecla
import com.suiteg.navegacion.entrada.MapaTeclas
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FlujoLectorInstrumentadoTest {
    @Test
    fun leePdf_avanzaConPedal_yMantieneBloqueoDeConcierto() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val pdf = File(context.cacheDir, "suiteg-instrumentada-${SystemClock.elapsedRealtime()}.pdf")
        pdf.writeBytes(pdfDeDosPaginas())
        val app = context.applicationContext as SuiteGApp
        val device = UiDevice.getInstance(instrumentation)
        device.setOrientationLeft()
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(Uri.fromFile(pdf), "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        try {
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                esperarEstado(app) { ui ->
                    ui.fase == FaseLector.LEYENDO && ui.totalPaginas == 2 && ui.pagina == 0
                }

                val ahora = SystemClock.uptimeMillis()
                val pulsacion = KeyEvent(ahora, ahora, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0)
                // El evento sintético va al teclado virtual (deviceId = -1), que en el emulador tiene su
                // propio descriptor. La tecla se asigna con ese mismo descriptor, como haría la app al aprenderla.
                val clave = pulsacion.aEventoTecla().let { ClaveTecla(it.descriptorDispositivo, it.keyCode) }
                app.contenedor.guardarMapa(MapaTeclas.VACIO.asignar(Accion.SIGUIENTE, listOf(clave)))
                scenario.onActivity { activity ->
                    assertTrue(
                        "El pedal no consumió la tecla asignada $clave",
                        activity.dispatchKeyEvent(pulsacion),
                    )
                }
                esperarEstado(app) { it.indiceVista == 1 && it.pagina == 1 }

                assertTrue("No apareció el botón Bloquear", device.wait(Until.hasObject(By.text("Bloquear")), 10_000))
                device.findObject(By.text("Bloquear")).click()
                esperarEstado(app) { it.bloqueado }
                device.pressBack()
                esperarEstado(app) { it.bloqueado }
                assertEquals(1, app.contenedor.sesion?.ui?.value?.indiceVista)
            }
        } finally {
            app.contenedor.guardarMapa(MapaTeclas.VACIO)
            pdf.delete()
            device.setOrientationNatural()
        }
    }

    private fun esperarEstado(app: SuiteGApp, condicion: (EstadoLectorUi) -> Boolean) {
        val limite = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < limite) {
            val ui = app.contenedor.sesion?.ui?.value
            if (ui != null && condicion(ui)) return
            Thread.sleep(100)
        }
        val ui = app.contenedor.sesion?.ui?.value
        assertNotNull("La sesión de lectura no llegó al estado esperado: $ui", ui)
        assertTrue("Estado final inesperado: $ui", condicion(requireNotNull(ui)))
    }

    private fun pdfDeDosPaginas(): ByteArray {
        val contenidoUno = "BT /F1 24 Tf 30 330 Td (Fixture Suite-G pagina 1) Tj ET"
        val contenidoDos = "BT /F1 24 Tf 30 330 Td (Fixture Suite-G pagina 2) Tj ET"
        val objetos = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F1 7 0 R >> >> /Contents 4 0 R >>",
            "<< /Length ${contenidoUno.toByteArray(StandardCharsets.US_ASCII).size} >>\nstream\n$contenidoUno\nendstream",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F1 7 0 R >> >> /Contents 6 0 R >>",
            "<< /Length ${contenidoDos.toByteArray(StandardCharsets.US_ASCII).size} >>\nstream\n$contenidoDos\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )
        val documento = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf(0)
        objetos.forEachIndexed { indice, objeto ->
            offsets += documento.toString().toByteArray(StandardCharsets.US_ASCII).size
            documento.append("${indice + 1} 0 obj\n$objeto\nendobj\n")
        }
        val posicionXref = documento.toString().toByteArray(StandardCharsets.US_ASCII).size
        documento.append("xref\n0 ${objetos.size + 1}\n0000000000 65535 f \n")
        offsets.drop(1).forEach { offset -> documento.append(String.format(Locale.US, "%010d 00000 n \n", offset)) }
        documento.append(
            "trailer\n<< /Size ${objetos.size + 1} /Root 1 0 R >>\n" +
                "startxref\n$posicionXref\n%%EOF\n",
        )
        return documento.toString().toByteArray(StandardCharsets.US_ASCII)
    }
}
