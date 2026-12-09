package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;

import org.springframework.stereotype.Service;

import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.common.SolicitudInvalidaException;
import com.evamoreno.inventario.facturacion.FacturacionDto.Consultado;
import com.evamoreno.inventario.facturacion.FacturacionDto.DatosConsulta;
import com.evamoreno.inventario.facturacion.FacturacionDto.Emisor;

/**
 * La página pública donde el cliente ve y descarga su comprobante, sin cuenta: lo encuentra con 4 datos que solo
 * tiene quien lo recibió (número, fecha, total y su RUC o DNI). Si algo no coincide, no dice qué, y tras muchos
 * intentos fallidos hay que esperar ({@link LimiteDeConsultas}). SUNAT pide que estén disponibles un año.
 */
@Service
class ConsultaPublica {

    static final String NO_ENCONTRADO = "No encontramos un comprobante con esos datos. Revisa el número, la fecha, el "
            + "total y tu RUC o DNI.";

    private final Comprobantes comprobantes;
    private final ConfiguracionFacturacion configuracion;
    private final FacturacionService facturacion;
    private final LimiteDeConsultas limite;

    ConsultaPublica(Comprobantes comprobantes, ConfiguracionFacturacion configuracion, FacturacionService facturacion,
            LimiteDeConsultas limite) {
        this.comprobantes = comprobantes;
        this.configuracion = configuracion;
        this.facturacion = facturacion;
        this.limite = limite;
    }

    Emisor emisor() {
        return configuracion.emisor();
    }

    /** @param quien la dirección IP de quien consulta */
    Consultado consultar(DatosConsulta datos, String quien) {
        return comprobantes.consultado(buscar(datos, quien));
    }

    FacturacionService.Pdf pdf(DatosConsulta datos, String quien) {
        return facturacion.pdf(buscar(datos, quien));
    }

    /** El XML firmado: el comprobante electrónico en sí. */
    Archivo xml(DatosConsulta datos, String quien) {
        Comprobantes.Guardado g = comprobantes.obtener(buscar(datos, quien));
        return new Archivo(g.datos().nombreArchivo() + ".xml", g.xml());
    }

    record Archivo(String nombre, byte[] contenido) {
    }

    private Long buscar(DatosConsulta datos, String quien) {
        limite.exigirPermitido(quien);
        Matcher numero = Comprobantes.NUMERO_BUSCADO.matcher(texto(datos.numero()).toUpperCase());
        if (!numero.matches()) {
            throw new SolicitudInvalidaException(texto(datos.numero()).isEmpty() ? "Escribe el número del comprobante"
                    : "Escribe el número como sale en el comprobante, por ejemplo F002-000123");
        }
        LocalDate fecha = fecha(datos.fecha());
        BigDecimal total = total(datos.total());
        String documento = texto(datos.documento()).replaceAll("\\s", "");
        if (!documento.isEmpty() && !DocumentoIdentidad.esDni(documento) && !DocumentoIdentidad.esRuc(documento)) {
            throw new SolicitudInvalidaException(documento.matches("\\d{11}") ? "Ese RUC no es válido: revisa los números"
                    : "El RUC tiene 11 números y el DNI 8: revísalo");
        }
        return comprobantes.buscar(numero.group(1), Integer.parseInt(numero.group(2)), fecha, total, documento)
                .orElseThrow(() -> {
                    limite.anotarFallo(quien);
                    return new RecursoNoEncontradoException(NO_ENCONTRADO);
                });
    }

    private static LocalDate fecha(String texto) {
        try {
            return LocalDate.parse(texto(texto));
        } catch (DateTimeParseException e) {
            throw new SolicitudInvalidaException("Elige la fecha de emisión");
        }
    }

    /** "398.00", "398,00", "S/ 1,398.00"... */
    private static BigDecimal total(String texto) {
        String numero = texto(texto).replaceAll("[^0-9.,]", "");
        numero = numero.contains(".") ? numero.replace(",", "") : numero.replace(",", ".");
        try {
            BigDecimal total = new BigDecimal(numero);
            if (total.signum() > 0) {
                return total;
            }
        } catch (NumberFormatException e) {
            // abajo
        }
        throw new SolicitudInvalidaException("Escribe el total, por ejemplo 398.00");
    }

    private static String texto(String texto) {
        return texto == null ? "" : texto.strip();
    }
}
