package com.evamoreno.inventario.facturacion;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.evamoreno.inventario.facturacion.ClienteSunat.Respuesta;
import com.evamoreno.inventario.facturacion.Comprobantes.PorEnviar;

import jakarta.annotation.PreDestroy;

/**
 * Envía los comprobantes a SUNAT, de uno en uno. Si SUNAT no responde, lo vuelve a intentar sola, cada vez con más
 * espera, y también al arrancar. Mientras no haya nada pendiente no consulta la base de datos, para dejarla dormir.
 */
@Component
class EnvioDeComprobantes {

    private static final Logger LOG = LoggerFactory.getLogger(EnvioDeComprobantes.class);
    /** Minutos hasta el siguiente intento; después del último, siempre ese. */
    private static final int[] ESPERAS = { 1, 2, 5, 15, 30, 60 };

    private final Comprobantes comprobantes;
    private final ConexionSunat sunat;
    private final ScheduledExecutorService reloj = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("envio-sunat").factory());
    private final AtomicBoolean programado = new AtomicBoolean();

    EnvioDeComprobantes(Comprobantes comprobantes, ConexionSunat sunat) {
        this.comprobantes = comprobantes;
        this.sunat = sunat;
    }

    /** Envía un comprobante y guarda lo que responde SUNAT. Si ya se envió, no hace nada. */
    synchronized void enviar(Long id) {
        PorEnviar c = comprobantes.nuevoIntento(id);
        if (c == null) {
            return;
        }
        Respuesta respuesta = sunat.cliente().enviar(c.ruc(), c.tipo(), c.serie(), c.numero(), c.xml(), c.intento() > 1);
        if (respuesta instanceof Respuesta.SinRespuesta) {
            programar(ESPERAS[Math.min(c.intento(), ESPERAS.length) - 1]);
        }
        comprobantes.guardarRespuesta(id, c.intento(), respuesta);
    }

    @EventListener(ApplicationReadyEvent.class)
    void alArrancar() {
        if (sunat.ambiente() != Ambiente.APAGADO) {
            programar(ESPERAS[0]);
        }
    }

    private void programar(int minutos) {
        if (programado.compareAndSet(false, true)) {
            try {
                reloj.schedule(this::enviarPendientes, minutos, TimeUnit.MINUTES);
            } catch (RejectedExecutionException e) {
                LOG.info("La app se está apagando: lo pendiente se envía al volver a arrancar");
            }
        }
    }

    void enviarPendientes() {
        programado.set(false);
        try {
            comprobantes.porEnviar().forEach(this::enviar);
        } catch (RuntimeException e) { // por ejemplo, la base de datos no respondió
            LOG.warn("No se pudieron enviar los comprobantes pendientes", e);
            programar(ESPERAS[ESPERAS.length - 1]);
        }
    }

    @PreDestroy
    void apagar() {
        reloj.shutdownNow();
    }
}
