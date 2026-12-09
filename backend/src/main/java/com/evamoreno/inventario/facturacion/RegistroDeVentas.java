package com.evamoreno.inventario.facturacion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.evamoreno.inventario.common.HojaExcel;
import com.evamoreno.inventario.facturacion.FacturacionDto.EnLista;

/**
 * El registro de ventas de un periodo en Excel, para el contador: una fila por comprobante. Las notas de crédito van
 * en negativo y los rechazados, sin montos (no valen).
 */
final class RegistroDeVentas {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private RegistroDeVentas() {
    }

    static byte[] excel(List<EnLista> comprobantes, LocalDate desde, LocalDate hasta, Ambiente ambiente, ZoneId zona) {
        try (XSSFWorkbook libro = new XSSFWorkbook()) {
            HojaExcel hoja = new HojaExcel(libro, "Registro de ventas");
            hoja.lineaSuelta("Registro de ventas", 13, true);
            hoja.lineaSuelta("Del " + desde.format(FECHA) + " al " + hasta.format(FECHA)
                    + " · Las notas de crédito restan; los rechazados no valen y no suman", 9, false);
            if (ambiente != Ambiente.PRODUCCION) {
                hoja.lineaSuelta("PRUEBA - SIN VALOR LEGAL", 11, true);
            }
            hoja.saltarFila();
            int titulos = hoja.filaActual();
            hoja.titulos(new String[] { "FECHA", "TIPO", "NÚMERO", "RUC / DNI", "CLIENTE", "VALOR DE VENTA", "IGV",
                    "TOTAL", "ESTADO", "REFERENCIA", "NOTA DE PEDIDO" },
                    new double[] { 11, 14, 13, 12, 34, 12, 10, 11, 25, 30, 13 });
            BigDecimal gravada = BigDecimal.ZERO;
            BigDecimal igv = BigDecimal.ZERO;
            BigDecimal total = BigDecimal.ZERO;
            for (EnLista c : comprobantes) {
                boolean vale = c.estado() != EstadoComprobante.RECHAZADO;
                BigDecimal signo = c.tipo() == TipoComprobante.NOTA_CREDITO ? BigDecimal.ONE.negate() : BigDecimal.ONE;
                XSSFRow fila = hoja.fila();
                HojaExcel.celda(fila, 0, c.emitidoEn().atZone(zona).toLocalDate().format(FECHA), hoja.numero);
                HojaExcel.celda(fila, 1, tipo(c.tipo()), hoja.texto);
                HojaExcel.celda(fila, 2, c.numero(), hoja.numero);
                HojaExcel.celda(fila, 3, c.documento() == null ? "-" : c.documento(), hoja.numero);
                HojaExcel.celda(fila, 4, c.cliente(), hoja.texto);
                if (vale) {
                    HojaExcel.celda(fila, 5, c.gravada().multiply(signo), hoja.dinero);
                    HojaExcel.celda(fila, 6, c.igv().multiply(signo), hoja.dinero);
                    HojaExcel.celda(fila, 7, c.total().multiply(signo), hoja.dinero);
                    gravada = gravada.add(c.gravada().multiply(signo));
                    igv = igv.add(c.igv().multiply(signo));
                    total = total.add(c.total().multiply(signo));
                } else {
                    for (int columna = 5; columna <= 7; columna++) {
                        HojaExcel.celda(fila, columna, (Number) null, hoja.dinero);
                    }
                }
                HojaExcel.celda(fila, 8, estado(c), hoja.texto);
                HojaExcel.celda(fila, 9, c.modifica() == null ? null : "Anula " + c.modifica() + ": " + c.motivo(),
                        hoja.texto);
                HojaExcel.celda(fila, 10, c.nota(), hoja.numero);
            }
            hoja.terminar(titulos, 11, true); // los filtros no incluyen la fila del total
            XSSFRow suma = hoja.fila();
            HojaExcel.celda(suma, 4, "TOTAL (" + comprobantes.size() + " comprobantes)", hoja.texto);
            HojaExcel.celda(suma, 5, gravada, hoja.dinero);
            HojaExcel.celda(suma, 6, igv, hoja.dinero);
            HojaExcel.celda(suma, 7, total, hoja.dinero);

            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String tipo(TipoComprobante tipo) {
        return switch (tipo) {
            case FACTURA -> "Factura";
            case BOLETA -> "Boleta";
            case NOTA_CREDITO -> "Nota de crédito";
        };
    }

    private static String estado(EnLista c) {
        if (c.anuladoCon() != null) {
            return "Anulada con " + c.anuladoCon();
        }
        return switch (c.estado()) {
            case ACEPTADO -> "Aceptada";
            case POR_ENVIAR -> "Por enviar a SUNAT";
            case RECHAZADO -> "Rechazada (no vale)";
        };
    }
}
