package com.evamoreno.inventario.facturacion;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.facturacion.FacturacionDto.Certificado;

/**
 * El ambiente de facturación, el certificado y el servicio de SUNAT, según las variables de entorno. Si algo está mal
 * puesto, la app arranca igual (el inventario no depende de esto) y avisa al querer facturar.
 */
@Component
class ConexionSunat {

    private static final Logger LOG = LoggerFactory.getLogger(ConexionSunat.class);
    private static final Duration ESPERA = Duration.ofSeconds(30);

    // Ambiente de pruebas: el usuario y la clave son públicos, los mismos para todos. El certificado lo hizo la app
    // para esto: no vale para comprobantes reales.
    private static final String PRUEBAS_ENVIO = "https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService";
    private static final String PRUEBAS_USUARIO = "MODDATOS";
    private static final String PRUEBAS_CLAVE = "moddatos";
    private static final String PRUEBAS_CERTIFICADO = "/sunat/certificado-de-prueba.p12";
    private static final String PRUEBAS_CERTIFICADO_CLAVE = "prueba123";

    private static final String ENVIO = "https://e-factura.sunat.gob.pe/ol-ti-itcpfegem/billService";
    private static final String CONSULTA = "https://e-factura.sunat.gob.pe/ol-it-wsconscpegem/billConsultService";

    private final Ambiente ambiente;
    private final String certificado;
    private final String certificadoClave;
    private final boolean conUsuario;
    private final ClienteSunat cliente;
    private final Clock clock;
    private FirmaDigital firma;

    ConexionSunat(@Value("${app.facturacion.ambiente}") String ambiente,
            @Value("${app.facturacion.certificado}") String certificado,
            @Value("${app.facturacion.certificado-clave}") String certificadoClave,
            @Value("${app.facturacion.usuario}") String usuario, @Value("${app.facturacion.clave}") String clave,
            @Value("${app.facturacion.url-envio}") String urlEnvio,
            @Value("${app.facturacion.url-consulta}") String urlConsulta, Clock clock) {
        this.ambiente = leer(ambiente);
        this.certificado = certificado;
        this.certificadoClave = certificadoClave;
        this.clock = clock;
        boolean real = this.ambiente == Ambiente.PRODUCCION;
        this.conUsuario = !real || !usuario.isBlank() && !clave.isBlank();
        this.cliente = new ClienteSunat(elegir(urlEnvio, real ? ENVIO : PRUEBAS_ENVIO),
                elegir(urlConsulta, real ? CONSULTA : null), real ? usuario.strip() : PRUEBAS_USUARIO,
                real ? clave : PRUEBAS_CLAVE, ESPERA);
    }

    Ambiente ambiente() {
        return ambiente;
    }

    ClienteSunat cliente() {
        return cliente;
    }

    /** El certificado, listo para firmar. */
    synchronized FirmaDigital firma() {
        if (!conUsuario) {
            throw new ConflictoException("Falta el usuario SOL o su clave en la configuración del servidor");
        }
        FirmaDigital cargada = cargada();
        if (cargada.vencido(clock.instant())) {
            throw new ConflictoException("El certificado digital ya venció: hay que renovarlo para facturar");
        }
        return cargada;
    }

    /** Hasta cuándo vale el certificado, para avisar antes de que venza. Null si la facturación está apagada. */
    synchronized Certificado certificado() {
        if (ambiente == Ambiente.APAGADO) {
            return null;
        }
        try {
            return new Certificado(cargada().vence(clock.getZone()), null);
        } catch (ConflictoException e) {
            return new Certificado(null, e.getMessage());
        }
    }

    private FirmaDigital cargada() {
        if (firma == null) {
            firma = ambiente == Ambiente.PRODUCCION ? firmaReal() : firmaDePrueba();
        }
        return firma;
    }

    private FirmaDigital firmaReal() {
        if (certificado.isBlank()) {
            throw new ConflictoException("Falta el certificado digital en la configuración del servidor");
        }
        try {
            return FirmaDigital.de(Base64.getMimeDecoder().decode(certificado), certificadoClave);
        } catch (IllegalStateException | IllegalArgumentException e) {
            LOG.error("No se pudo abrir el certificado digital", e);
            throw new ConflictoException("No se pudo abrir el certificado digital: revisa el archivo y su contraseña");
        }
    }

    private static FirmaDigital firmaDePrueba() {
        try (InputStream archivo = ConexionSunat.class.getResourceAsStream(PRUEBAS_CERTIFICADO)) {
            return FirmaDigital.de(archivo.readAllBytes(), PRUEBAS_CERTIFICADO_CLAVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Ambiente leer(String texto) {
        try {
            return texto.isBlank() ? Ambiente.APAGADO : Ambiente.valueOf(texto.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            LOG.error("SUNAT_AMBIENTE debe ser APAGADO, PRUEBAS o PRODUCCION: la facturación queda apagada");
            return Ambiente.APAGADO;
        }
    }

    private static String elegir(String indicada, String normal) {
        return indicada.isBlank() ? normal : indicada.strip();
    }
}
