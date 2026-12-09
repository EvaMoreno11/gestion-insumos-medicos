package com.evamoreno.inventario.facturacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.evamoreno.inventario.common.DemasiadosIntentosException;

/**
 * Para que nadie pruebe números al azar en la consulta pública: tras {@value #FALLOS_POR_PERSONA} consultas sin
 * resultado en {@link #VENTANA}, esa conexión (su dirección IP) espera hasta que la más antigua cumpla ese tiempo. Como
 * una dirección se puede disfrazar, también hay un tope para todos juntos. Se guarda en memoria: al reiniciar el
 * servidor empieza de cero, y no importa.
 */
@Component
class LimiteDeConsultas {

    private static final Logger LOG = LoggerFactory.getLogger(LimiteDeConsultas.class);

    static final int FALLOS_POR_PERSONA = 10;
    static final int FALLOS_EN_TOTAL = 200;
    static final Duration VENTANA = Duration.ofMinutes(15);

    private final Clock clock;
    private final Map<String, Deque<Instant>> porPersona = new HashMap<>();
    private final Deque<Instant> todos = new ArrayDeque<>();

    LimiteDeConsultas(Clock clock) {
        this.clock = clock;
    }

    /** @throws DemasiadosIntentosException si ya falló demasiadas veces y debe esperar */
    synchronized void exigirPermitido(String quien) {
        Instant ahora = clock.instant();
        olvidarViejos(ahora);
        Deque<Instant> suyos = porPersona.get(quien);
        Instant desde = suyos != null && suyos.size() >= FALLOS_POR_PERSONA ? suyos.peekFirst()
                : todos.size() >= FALLOS_EN_TOTAL ? todos.peekFirst() : null;
        if (desde != null) {
            long segundos = Duration.between(ahora, desde.plus(VENTANA)).toSeconds();
            long minutos = Math.max(1, (segundos + 59) / 60); // 14 min 10 s se muestra como "15 minutos"
            throw new DemasiadosIntentosException("Hubo muchas consultas sin resultado. Espera " + minutos
                    + (minutos == 1 ? " minuto" : " minutos") + " e intenta de nuevo.");
        }
    }

    synchronized void anotarFallo(String quien) {
        Instant ahora = clock.instant();
        Deque<Instant> suyos = porPersona.computeIfAbsent(quien, q -> new ArrayDeque<>());
        suyos.addLast(ahora);
        todos.addLast(ahora);
        if (suyos.size() == FALLOS_POR_PERSONA) {
            LOG.warn("Consulta de comprobantes: {} fallos seguidos desde {}, queda en espera", FALLOS_POR_PERSONA, quien);
        }
        if (todos.size() == FALLOS_EN_TOTAL) {
            LOG.warn("Consulta de comprobantes: {} fallos en {} minutos, queda en espera para todos", FALLOS_EN_TOTAL,
                    VENTANA.toMinutes());
        }
    }

    /** Así la memoria no crece: solo quedan los fallos de los últimos minutos. */
    private void olvidarViejos(Instant ahora) {
        Instant limite = ahora.minus(VENTANA);
        quitarAntes(todos, limite);
        for (Iterator<Deque<Instant>> it = porPersona.values().iterator(); it.hasNext();) {
            Deque<Instant> suyos = it.next();
            quitarAntes(suyos, limite);
            if (suyos.isEmpty()) {
                it.remove();
            }
        }
    }

    private static void quitarAntes(Deque<Instant> fallos, Instant limite) {
        while (!fallos.isEmpty() && !fallos.peekFirst().isAfter(limite)) {
            fallos.removeFirst();
        }
    }
}
