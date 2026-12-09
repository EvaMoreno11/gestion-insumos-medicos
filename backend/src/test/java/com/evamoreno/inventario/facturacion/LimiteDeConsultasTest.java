package com.evamoreno.inventario.facturacion;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import com.evamoreno.inventario.common.DemasiadosIntentosException;

/** Tras muchas consultas sin resultado, hay que esperar. */
class LimiteDeConsultasTest {

    /** Un reloj que se adelanta a mano. */
    private static final class Reloj extends Clock {
        private Instant ahora = Instant.parse("2026-06-15T17:00:00Z");

        void avanzar(Duration tiempo) {
            ahora = ahora.plus(tiempo);
        }

        @Override
        public Instant instant() {
            return ahora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("America/Lima");
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }

    private final Reloj reloj = new Reloj();
    private final LimiteDeConsultas limite = new LimiteDeConsultas(reloj);

    private void fallar(String quien, int veces) {
        for (int i = 0; i < veces; i++) {
            limite.exigirPermitido(quien);
            limite.anotarFallo(quien);
        }
    }

    @Test
    void despuesDeDiezFallosEsperaHastaQueElPrimeroCumplaQuinceMinutos() {
        fallar("1.1.1.1", 1);
        reloj.avanzar(Duration.ofMinutes(5));
        fallar("1.1.1.1", LimiteDeConsultas.FALLOS_POR_PERSONA - 1);
        reloj.avanzar(Duration.ofSeconds(10));

        assertThatThrownBy(() -> limite.exigirPermitido("1.1.1.1"))
                .isInstanceOf(DemasiadosIntentosException.class).hasMessageContaining("Espera 10 minutos");
        assertThatCode(() -> limite.exigirPermitido("2.2.2.2")).doesNotThrowAnyException();

        // Al cumplir 15 minutos el primer fallo, puede intentar una vez más
        reloj.avanzar(Duration.ofSeconds(9 * 60 + 50));
        assertThatCode(() -> limite.exigirPermitido("1.1.1.1")).doesNotThrowAnyException();
        limite.anotarFallo("1.1.1.1");
        assertThatThrownBy(() -> limite.exigirPermitido("1.1.1.1")).hasMessageContaining("Espera 5 minutos");
    }

    @Test
    void conMuchosFallosDeTodosEsperanTodos() {
        for (int i = 0; i < LimiteDeConsultas.FALLOS_EN_TOTAL; i++) {
            fallar("10.0.0." + i, 1);
        }
        assertThatThrownBy(() -> limite.exigirPermitido("3.3.3.3")).hasMessageContaining("Espera 15 minutos");
        reloj.avanzar(LimiteDeConsultas.VENTANA);
        assertThatCode(() -> limite.exigirPermitido("3.3.3.3")).doesNotThrowAnyException();
    }

    @Test
    void elUltimoMinutoSeDiceEnSingular() {
        fallar("1.1.1.1", LimiteDeConsultas.FALLOS_POR_PERSONA);
        reloj.avanzar(Duration.ofMinutes(14).plusSeconds(30));
        assertThatThrownBy(() -> limite.exigirPermitido("1.1.1.1")).hasMessageContaining("Espera 1 minuto e");
    }
}
