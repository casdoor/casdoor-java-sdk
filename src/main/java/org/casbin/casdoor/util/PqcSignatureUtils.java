// Copyright 2026 The Casdoor Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.casbin.casdoor.util;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.Certificate;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.jcajce.spec.ContextParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.casbin.casdoor.exception.AuthException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;

/**
 * Verifies the ML-DSA (RFC 9964) and composite ML-DSA (draft-ietf-jose-pq-composite-sigs) JWS signatures of Casdoor.
 */
public final class PqcSignatureUtils {
    private static final Provider PROVIDER = new BouncyCastleProvider();
    private static final byte[] COMPOSITE_PREFIX = "CompositeAlgorithmSignatures2025".getBytes(StandardCharsets.US_ASCII);

    private static final String OID_EC_PUBLIC_KEY = "1.2.840.10045.2.1";
    private static final String OID_ED25519 = "1.3.101.112";

    private static final class MlDsa {
        final String oid;
        final int publicKeySize;
        final int signatureSize;

        MlDsa(String oid, int publicKeySize, int signatureSize) {
            this.oid = oid;
            this.publicKeySize = publicKeySize;
            this.signatureSize = signatureSize;
        }
    }

    private static final MlDsa ML_DSA_44 = new MlDsa("2.16.840.1.101.3.4.3.17", 1312, 2420);
    private static final MlDsa ML_DSA_65 = new MlDsa("2.16.840.1.101.3.4.3.18", 1952, 3309);
    private static final MlDsa ML_DSA_87 = new MlDsa("2.16.840.1.101.3.4.3.19", 2592, 4627);

    private static final class Algorithm {
        final String oid;
        final MlDsa mlDsa;
        // the curve OID for ECDSA, "Ed25519", or null for pure ML-DSA
        final String traditional;
        final int traditionalKeySize;
        final String traditionalSignature;
        final String preHash;
        final byte[] label;

        Algorithm(String oid, MlDsa mlDsa, String traditional, int traditionalKeySize, String traditionalSignature, String preHash, String label) {
            this.oid = oid;
            this.mlDsa = mlDsa;
            this.traditional = traditional;
            this.traditionalKeySize = traditionalKeySize;
            this.traditionalSignature = traditionalSignature;
            this.preHash = preHash;
            this.label = label == null ? null : label.getBytes(StandardCharsets.US_ASCII);
        }
    }

    private static final java.util.Map<String, Algorithm> ALGORITHMS = new HashMap<>();

    static {
        ALGORITHMS.put("ML-DSA-44", new Algorithm(ML_DSA_44.oid, ML_DSA_44, null, 0, null, null, null));
        ALGORITHMS.put("ML-DSA-65", new Algorithm(ML_DSA_65.oid, ML_DSA_65, null, 0, null, null, null));
        ALGORITHMS.put("ML-DSA-87", new Algorithm(ML_DSA_87.oid, ML_DSA_87, null, 0, null, null, null));
        ALGORITHMS.put("ML-DSA-44-ES256", new Algorithm("1.3.6.1.5.5.7.6.40", ML_DSA_44, "1.2.840.10045.3.1.7", 65, "SHA256withECDSA", "SHA-256", "COMPSIG-MLDSA44-ECDSA-P256-SHA256"));
        ALGORITHMS.put("ML-DSA-65-ES256", new Algorithm("1.3.6.1.5.5.7.6.45", ML_DSA_65, "1.2.840.10045.3.1.7", 65, "SHA256withECDSA", "SHA-512", "COMPSIG-MLDSA65-ECDSA-P256-SHA512"));
        ALGORITHMS.put("ML-DSA-65-ES384", new Algorithm("1.3.6.1.5.5.7.6.46", ML_DSA_65, "1.3.132.0.34", 97, "SHA384withECDSA", "SHA-512", "COMPSIG-MLDSA65-ECDSA-P384-SHA512"));
        ALGORITHMS.put("ML-DSA-87-ES384", new Algorithm("1.3.6.1.5.5.7.6.49", ML_DSA_87, "1.3.132.0.34", 97, "SHA384withECDSA", "SHA-512", "COMPSIG-MLDSA87-ECDSA-P384-SHA512"));
        ALGORITHMS.put("ML-DSA-44-Ed25519", new Algorithm("1.3.6.1.5.5.7.6.39", ML_DSA_44, "Ed25519", 32, "Ed25519", "SHA-512", "COMPSIG-MLDSA44-Ed25519-SHA512"));
    }

    private PqcSignatureUtils() {
    }

    public static boolean isPqcAlgorithm(String alg) {
        return alg != null && ALGORITHMS.containsKey(alg);
    }

    /**
     * Verifies a JWS signature with the public key of the certificate.
     * @param alg the "alg" of the JWS header, one of the ML-DSA or composite ML-DSA algorithms
     * @param certificate the PEM of the X.509 certificate
     * @param signingInput the ASCII bytes of "base64url(header).base64url(payload)"
     * @param signature the decoded JWS signature
     * @return whether the signature is valid
     */
    public static boolean verify(String alg, String certificate, byte[] signingInput, byte[] signature) {
        Algorithm algorithm = ALGORITHMS.get(alg);
        if (algorithm == null) {
            throw new AuthException("Unsupported jwt algorithm: " + alg);
        }

        SubjectPublicKeyInfo publicKeyInfo = parsePublicKeyInfo(certificate);
        if (!algorithm.oid.equals(publicKeyInfo.getAlgorithm().getAlgorithm().getId())) {
            throw new AuthException("Public key type mismatch for " + alg + " algorithm.");
        }
        byte[] publicKey = publicKeyInfo.getPublicKeyData().getBytes();

        MlDsa mlDsa = algorithm.mlDsa;
        try {
            if (algorithm.traditional == null) {
                if (publicKey.length != mlDsa.publicKeySize || signature.length != mlDsa.signatureSize) {
                    return false;
                }
                return verifyMlDsa(mlDsa, publicKey, null, signingInput, signature);
            }

            if (publicKey.length != mlDsa.publicKeySize + algorithm.traditionalKeySize || signature.length <= mlDsa.signatureSize) {
                return false;
            }
            byte[] mlDsaPublicKey = Arrays.copyOfRange(publicKey, 0, mlDsa.publicKeySize);
            byte[] tradPublicKey = Arrays.copyOfRange(publicKey, mlDsa.publicKeySize, publicKey.length);
            byte[] mlDsaSignature = Arrays.copyOfRange(signature, 0, mlDsa.signatureSize);
            byte[] tradSignature = Arrays.copyOfRange(signature, mlDsa.signatureSize, signature.length);

            // M' = Prefix || Label || len(ctx) = 0 || PH(M)
            byte[] digest = MessageDigest.getInstance(algorithm.preHash).digest(signingInput);
            byte[] message = new byte[COMPOSITE_PREFIX.length + algorithm.label.length + 1 + digest.length];
            System.arraycopy(COMPOSITE_PREFIX, 0, message, 0, COMPOSITE_PREFIX.length);
            System.arraycopy(algorithm.label, 0, message, COMPOSITE_PREFIX.length, algorithm.label.length);
            System.arraycopy(digest, 0, message, COMPOSITE_PREFIX.length + algorithm.label.length + 1, digest.length);

            boolean mlDsaValid = verifyMlDsa(mlDsa, mlDsaPublicKey, algorithm.label, message, mlDsaSignature);
            boolean tradValid = verifyTraditional(algorithm, tradPublicKey, message, tradSignature);
            return mlDsaValid && tradValid;
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean verifyMlDsa(MlDsa mlDsa, byte[] publicKey, byte[] context, byte[] message, byte[] signature) throws GeneralSecurityException, IOException {
        PublicKey key = generatePublicKey("ML-DSA", new AlgorithmIdentifier(new ASN1ObjectIdentifier(mlDsa.oid)), publicKey);
        Signature verifier = Signature.getInstance("ML-DSA", PROVIDER);
        verifier.initVerify(key);
        if (context != null) {
            verifier.setParameter(new ContextParameterSpec(context));
        }
        verifier.update(message);
        return verifier.verify(signature);
    }

    private static boolean verifyTraditional(Algorithm algorithm, byte[] publicKey, byte[] message, byte[] signature) throws GeneralSecurityException, IOException {
        PublicKey key;
        if ("Ed25519".equals(algorithm.traditional)) {
            key = generatePublicKey("Ed25519", new AlgorithmIdentifier(new ASN1ObjectIdentifier(OID_ED25519)), publicKey);
        } else {
            if (publicKey[0] != 0x04) {
                return false;
            }
            key = generatePublicKey("EC", new AlgorithmIdentifier(new ASN1ObjectIdentifier(OID_EC_PUBLIC_KEY), new ASN1ObjectIdentifier(algorithm.traditional)), publicKey);
        }
        Signature verifier = Signature.getInstance(algorithm.traditionalSignature, PROVIDER);
        verifier.initVerify(key);
        verifier.update(message);
        return verifier.verify(signature);
    }

    private static PublicKey generatePublicKey(String keyAlgorithm, AlgorithmIdentifier algorithmIdentifier, byte[] publicKey) throws GeneralSecurityException, IOException {
        byte[] encoded = new SubjectPublicKeyInfo(algorithmIdentifier, publicKey).getEncoded();
        return KeyFactory.getInstance(keyAlgorithm, PROVIDER).generatePublic(new X509EncodedKeySpec(encoded));
    }

    private static SubjectPublicKeyInfo parsePublicKeyInfo(String certificate) {
        if (certificate == null) {
            throw new AuthException("The certificate should not be empty.");
        }
        String begin = "-----BEGIN CERTIFICATE-----";
        String end = "-----END CERTIFICATE-----";
        int beginIndex = certificate.indexOf(begin);
        int endIndex = certificate.indexOf(end, beginIndex + 1);
        if (beginIndex < 0 || endIndex < 0) {
            throw new AuthException("Cannot parse the certificate.");
        }
        try {
            byte[] der = Base64.getMimeDecoder().decode(certificate.substring(beginIndex + begin.length(), endIndex));
            return Certificate.getInstance(der).getSubjectPublicKeyInfo();
        } catch (RuntimeException e) {
            throw new AuthException("Cannot parse the certificate.", e);
        }
    }
}
