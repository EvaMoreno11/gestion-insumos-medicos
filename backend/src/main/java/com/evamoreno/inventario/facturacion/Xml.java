package com.evamoreno.inventario.facturacion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/** Leer y escribir XML. Al leer no se aceptan DTD ni archivos externos: la respuesta llega de internet. */
final class Xml {

    private Xml() {
    }

    static Document nuevo() {
        return constructor().newDocument();
    }

    static Document leer(byte[] xml) throws IOException {
        try {
            return constructor().parse(new ByteArrayInputStream(xml));
        } catch (SAXException e) {
            throw new IOException("No es un XML válido", e);
        }
    }

    static byte[] escribir(Document documento) {
        try {
            Transformer transformador = TransformerFactory.newDefaultInstance().newTransformer();
            transformador.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            documento.setXmlStandalone(true);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            transformador.transform(new DOMSource(documento), new StreamResult(salida));
            return salida.toByteArray();
        } catch (TransformerException e) {
            throw new IllegalStateException("No se pudo escribir el XML", e);
        }
    }

    /** Texto del primer elemento con ese nombre, en cualquier espacio de nombres; null si no está. */
    static String texto(Document documento, String nombre) {
        NodeList encontrados = documento.getElementsByTagNameNS("*", nombre);
        return encontrados.getLength() == 0 ? null : encontrados.item(0).getTextContent().strip();
    }

    private static DocumentBuilder constructor() {
        try {
            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newDefaultInstance();
            fabrica.setNamespaceAware(true);
            fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fabrica.setXIncludeAware(false);
            fabrica.setExpandEntityReferences(false);
            DocumentBuilder constructor = fabrica.newDocumentBuilder();
            constructor.setErrorHandler(null);
            return constructor;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }
}
