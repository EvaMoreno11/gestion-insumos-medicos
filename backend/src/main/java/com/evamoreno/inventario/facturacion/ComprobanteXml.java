package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;

/**
 * Arma la factura, boleta o nota de crédito en el formato de SUNAT (UBL 2.1). Cubre lo que vende el negocio: productos
 * con IGV, en soles, al contado o al crédito en una cuota. La nota de crédito anula una factura o boleta completa,
 * con sus mismas líneas. Los elementos van en el orden que exige el formato.
 */
final class ComprobanteXml {

    private static final String FACTURA = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String NOTA_CREDITO = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    private static final String CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    static final String EXT = "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2";
    private static final String XMLNS = "http://www.w3.org/2000/xmlns/";

    private static final String MONEDA = "PEN";
    private static final String VENTA_INTERNA = "0101";
    private static final String GRAVADO_CON_IGV = "10";
    private static final String PRECIO_CON_IGV = "01";
    private static final String LOCAL_PRINCIPAL = "0000";
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Document documento = Xml.nuevo();
    private final DatosComprobante datos;
    private final boolean nota;

    private ComprobanteXml(DatosComprobante datos) {
        this.datos = datos;
        this.nota = datos.tipo() == TipoComprobante.NOTA_CREDITO;
        if (nota != (datos.referencia() != null)) {
            throw new IllegalArgumentException("Solo una nota de crédito lleva la factura o boleta que anula");
        }
    }

    /** El comprobante sin firmar; la firma va dentro de {@code ext:ExtensionContent}. */
    static Document generar(DatosComprobante datos) {
        return new ComprobanteXml(datos).armar();
    }

    private Document armar() {
        String espacio = nota ? NOTA_CREDITO : FACTURA;
        Element raiz = documento.createElementNS(espacio, nota ? "CreditNote" : "Invoice");
        raiz.setAttributeNS(XMLNS, "xmlns", espacio);
        raiz.setAttributeNS(XMLNS, "xmlns:cac", CAC);
        raiz.setAttributeNS(XMLNS, "xmlns:cbc", CBC);
        raiz.setAttributeNS(XMLNS, "xmlns:ext", EXT);
        documento.appendChild(raiz);

        Element extensiones = agregar(raiz, EXT, "ext:UBLExtensions");
        agregar(agregar(extensiones, EXT, "ext:UBLExtension"), EXT, "ext:ExtensionContent");
        dato(raiz, "UBLVersionID", "2.1");
        dato(raiz, "CustomizationID", "2.0");
        dato(raiz, "ID", datos.codigo());
        dato(raiz, "IssueDate", datos.fecha().toString());
        dato(raiz, "IssueTime", datos.hora().format(HORA));
        if (datos.vence() != null) {
            dato(raiz, "DueDate", datos.vence().toString());
        }
        if (!nota) {
            dato(raiz, "InvoiceTypeCode", datos.tipo().codigo()).setAttribute("listID", VENTA_INTERNA);
        }
        dato(raiz, "Note", MontoEnLetras.soles(datos.total())).setAttribute("languageLocaleID", "1000");
        dato(raiz, "DocumentCurrencyCode", MONEDA);
        if (nota) {
            referencia(raiz, datos.referencia());
        }

        firma(raiz);
        emisor(grupo(raiz, "AccountingSupplierParty"));
        receptor(grupo(raiz, "AccountingCustomerParty"));
        if (datos.tipo() == TipoComprobante.FACTURA) {
            formaDePago(raiz);
        }
        impuesto(raiz, datos.gravada(), datos.igv(), false);
        Element totales = grupo(raiz, "LegalMonetaryTotal");
        monto(totales, "LineExtensionAmount", datos.gravada());
        monto(totales, "TaxInclusiveAmount", datos.total());
        monto(totales, "PayableAmount", datos.total());
        int numero = 1;
        for (Linea linea : datos.lineas()) {
            linea(grupo(raiz, nota ? "CreditNoteLine" : "InvoiceLine"), numero++, linea);
        }
        return documento;
    }

    /** Qué comprobante anula y por qué. */
    private void referencia(Element raiz, Referencia r) {
        Element motivo = grupo(raiz, "DiscrepancyResponse");
        dato(motivo, "ReferenceID", r.codigo());
        dato(motivo, "ResponseCode", Referencia.ANULACION);
        dato(motivo, "Description", r.motivo());
        Element anulado = grupo(grupo(raiz, "BillingReference"), "InvoiceDocumentReference");
        dato(anulado, "ID", r.codigo());
        dato(anulado, "DocumentTypeCode", r.tipo().codigo());
    }

    /** Quién firma: apunta a la firma digital que se agrega después. */
    private void firma(Element raiz) {
        Emisor emisor = datos.emisor();
        Element firma = grupo(raiz, "Signature");
        dato(firma, "ID", emisor.ruc());
        Element parte = grupo(firma, "SignatoryParty");
        dato(grupo(parte, "PartyIdentification"), "ID", emisor.ruc());
        dato(grupo(parte, "PartyName"), "Name", emisor.razonSocial());
        dato(grupo(grupo(firma, "DigitalSignatureAttachment"), "ExternalReference"), "URI", "#" + FirmaDigital.ID);
    }

    private void emisor(Element grupo) {
        Emisor emisor = datos.emisor();
        Element parte = grupo(grupo, "Party");
        dato(grupo(parte, "PartyIdentification"), "ID", emisor.ruc()).setAttribute("schemeID", DocumentoIdentidad.RUC);
        if (emisor.nombreComercial() != null) {
            dato(grupo(parte, "PartyName"), "Name", emisor.nombreComercial());
        }
        Element legal = grupo(parte, "PartyLegalEntity");
        dato(legal, "RegistrationName", emisor.razonSocial());
        Element direccion = grupo(legal, "RegistrationAddress");
        dato(direccion, "AddressTypeCode", LOCAL_PRINCIPAL);
        if (emisor.direccion() != null) {
            dato(grupo(direccion, "AddressLine"), "Line", emisor.direccion());
        }
    }

    private void receptor(Element grupo) {
        Receptor receptor = datos.receptor();
        Element parte = grupo(grupo, "Party");
        dato(grupo(parte, "PartyIdentification"), "ID", receptor.documento() == null ? "-" : receptor.documento())
                .setAttribute("schemeID", DocumentoIdentidad.tipo(receptor.documento()));
        Element legal = grupo(parte, "PartyLegalEntity");
        dato(legal, "RegistrationName", receptor.nombre());
        if (receptor.direccion() != null) {
            dato(grupo(grupo(legal, "RegistrationAddress"), "AddressLine"), "Line", receptor.direccion());
        }
    }

    private void formaDePago(Element raiz) {
        LocalDate vence = datos.vence();
        Element forma = grupo(raiz, "PaymentTerms");
        dato(forma, "ID", "FormaPago");
        dato(forma, "PaymentMeansID", vence == null ? "Contado" : "Credito");
        if (vence != null) {
            monto(forma, "Amount", datos.total());
            Element cuota = grupo(raiz, "PaymentTerms");
            dato(cuota, "ID", "FormaPago");
            dato(cuota, "PaymentMeansID", "Cuota001");
            monto(cuota, "Amount", datos.total());
            dato(cuota, "PaymentDueDate", vence.toString());
        }
    }

    /** @param deLinea una línea lleva además el porcentaje y que está gravada */
    private void impuesto(Element padre, BigDecimal valor, BigDecimal igv, boolean deLinea) {
        Element total = grupo(padre, "TaxTotal");
        monto(total, "TaxAmount", igv);
        Element parte = grupo(total, "TaxSubtotal");
        monto(parte, "TaxableAmount", valor);
        monto(parte, "TaxAmount", igv);
        Element categoria = grupo(parte, "TaxCategory");
        if (deLinea) {
            dato(categoria, "Percent", DesgloseIgv.PORCENTAJE.toPlainString());
            dato(categoria, "TaxExemptionReasonCode", GRAVADO_CON_IGV);
        }
        Element esquema = grupo(categoria, "TaxScheme");
        dato(esquema, "ID", "1000");
        dato(esquema, "Name", "IGV");
        dato(esquema, "TaxTypeCode", "VAT");
    }

    private void linea(Element grupo, int numero, Linea linea) {
        dato(grupo, "ID", String.valueOf(numero));
        dato(grupo, nota ? "CreditedQuantity" : "InvoicedQuantity", String.valueOf(linea.cantidad()))
                .setAttribute("unitCode", Unidades.codigo(linea.unidad()));
        monto(grupo, "LineExtensionAmount", linea.valor());
        Element precio = grupo(grupo(grupo, "PricingReference"), "AlternativeConditionPrice");
        monto(precio, "PriceAmount", linea.precio());
        dato(precio, "PriceTypeCode", PRECIO_CON_IGV);
        impuesto(grupo, linea.valor(), linea.igv(), true);
        dato(grupo(grupo, "Item"), "Description", linea.descripcion());
        dato(grupo(grupo, "Price"), "PriceAmount", DesgloseIgv.valorUnitario(linea.precio()).toPlainString())
                .setAttribute("currencyID", MONEDA);
    }

    // ------------------------------------------------------------------ ayudas

    private Element agregar(Element padre, String espacio, String nombre) {
        Element elemento = documento.createElementNS(espacio, nombre);
        padre.appendChild(elemento);
        return elemento;
    }

    private Element grupo(Element padre, String nombre) {
        return agregar(padre, CAC, "cac:" + nombre);
    }

    private Element dato(Element padre, String nombre, String texto) {
        Element elemento = agregar(padre, CBC, "cbc:" + nombre);
        elemento.setTextContent(texto.replaceAll("\\p{Cntrl}+", " ")); // SUNAT no admite saltos de línea
        return elemento;
    }

    private void monto(Element padre, String nombre, BigDecimal monto) {
        dato(padre, nombre, monto.setScale(2, RoundingMode.UNNECESSARY).toPlainString())
                .setAttribute("currencyID", MONEDA);
    }
}
