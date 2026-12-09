package com.evamoreno.inventario.facturacion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;

import javax.xml.crypto.MarshalException;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignatureException;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;

import org.w3c.dom.Document;

/** Firma los comprobantes con el certificado digital del negocio (archivo .p12 o .pfx). */
final class FirmaDigital {

    /** La firma lleva este id y el comprobante apunta a él. */
    static final String ID = "SignatureSP";

    private final PrivateKey clave;
    private final X509Certificate certificado;

    private FirmaDigital(PrivateKey clave, X509Certificate certificado) {
        this.clave = clave;
        this.certificado = certificado;
    }

    /** @throws IllegalStateException si el archivo no es un certificado o la contraseña no es la suya */
    static FirmaDigital de(byte[] p12, String contrasena) {
        try {
            KeyStore almacen = KeyStore.getInstance("PKCS12");
            almacen.load(new ByteArrayInputStream(p12), contrasena.toCharArray());
            for (String alias : Collections.list(almacen.aliases())) {
                if (almacen.getKey(alias, contrasena.toCharArray()) instanceof PrivateKey clave) {
                    return new FirmaDigital(clave, (X509Certificate) almacen.getCertificate(alias));
                }
            }
            throw new IllegalStateException("El certificado digital no trae su clave privada");
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("No se pudo abrir el certificado digital: revisa el archivo y su contraseña",
                    e);
        }
    }

    boolean vencido(Instant ahora) {
        return ahora.isAfter(certificado.getNotAfter().toInstant());
    }

    /** El último día en que vale. */
    LocalDate vence(ZoneId zona) {
        return LocalDate.ofInstant(certificado.getNotAfter().toInstant(), zona);
    }

    /** Agrega la firma al documento y devuelve su resumen (hash), que va impreso en el PDF. */
    String firmar(Document documento) {
        try {
            XMLSignatureFactory fabrica = XMLSignatureFactory.getInstance("DOM");
            Reference todo = fabrica.newReference("", fabrica.newDigestMethod(DigestMethod.SHA256, null),
                    List.of(fabrica.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null)), null, null);
            SignedInfo contenido = fabrica.newSignedInfo(
                    fabrica.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                    fabrica.newSignatureMethod(SignatureMethod.RSA_SHA256, null), List.of(todo));
            KeyInfoFactory claves = fabrica.getKeyInfoFactory();
            KeyInfo quien = claves.newKeyInfo(List.of(claves.newX509Data(List.of(certificado))));

            DOMSignContext lugar = new DOMSignContext(clave,
                    documento.getElementsByTagNameNS(ComprobanteXml.EXT, "ExtensionContent").item(0));
            lugar.setDefaultNamespacePrefix("ds");
            fabrica.newXMLSignature(contenido, quien, null, ID, null).sign(lugar);
            return Xml.texto(documento, "DigestValue");
        } catch (GeneralSecurityException | MarshalException | XMLSignatureException e) {
            throw new IllegalStateException("No se pudo firmar el comprobante", e);
        }
    }
}
