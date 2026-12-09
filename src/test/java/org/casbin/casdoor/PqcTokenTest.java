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

package org.casbin.casdoor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.casbin.casdoor.config.Config;
import org.casbin.casdoor.entity.User;
import org.casbin.casdoor.exception.AuthException;
import org.casbin.casdoor.service.AuthService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

public class PqcTokenTest {

    private static AuthService newAuthService(String certificate) {
        return new AuthService(new Config("http://localhost:8000", "client-id", "client-secret", certificate, "built-in", "app-built-in"));
    }

    private static JsonNode loadVectors() throws IOException {
        try (InputStream in = PqcTokenTest.class.getResourceAsStream("/pqc-vectors.json")) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static JsonNode findVector(JsonNode vectors, String alg) {
        for (JsonNode vector : vectors.get("vectors")) {
            if (alg.equals(vector.get("alg").asText())) {
                return vector;
            }
        }
        throw new IllegalArgumentException(alg);
    }

    private static String flipSignatureByte(String token, boolean first) {
        int index = token.lastIndexOf('.');
        byte[] signature = Base64.getUrlDecoder().decode(token.substring(index + 1));
        signature[first ? 0 : signature.length - 1] ^= 0x01;
        return token.substring(0, index + 1) + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    }

    @Test
    public void testParsePqcTokens() throws IOException {
        JsonNode vectors = loadVectors();
        assertEquals(8, vectors.get("vectors").size());
        for (JsonNode vector : vectors.get("vectors")) {
            String alg = vector.get("alg").asText();
            AuthService authService = newAuthService(vector.get("certificate").asText());

            User user = authService.parseJwtToken(vector.get("accessToken").asText());
            assertEquals("admin", user.name, alg);
            User idUser = authService.parseJwtToken(vector.get("idToken").asText());
            assertEquals("admin", idUser.name, alg);

            assertThrows(AuthException.class, () -> authService.parseJwtToken(vector.get("tampered").asText()), alg);

            // both the first byte (ML-DSA part) and the last byte (traditional part of a composite) of the signature are checked
            assertThrows(AuthException.class, () -> authService.parseJwtToken(flipSignatureByte(vector.get("accessToken").asText(), true)), alg);
            assertThrows(AuthException.class, () -> authService.parseJwtToken(flipSignatureByte(vector.get("accessToken").asText(), false)), alg);
        }
    }

    @Test
    public void testRefusePqcTokensWithOtherKey() throws IOException {
        JsonNode vectors = loadVectors();

        JsonNode mlDsa44 = findVector(vectors, "ML-DSA-44");
        AuthService otherMlDsa44 = newAuthService(vectors.get("otherMlDsa44Certificate").asText());
        assertThrows(AuthException.class, () -> otherMlDsa44.parseJwtToken(mlDsa44.get("accessToken").asText()));
        assertThrows(AuthException.class, () -> otherMlDsa44.parseJwtToken(mlDsa44.get("idToken").asText()));

        JsonNode mlDsa65Es256 = findVector(vectors, "ML-DSA-65-ES256");
        AuthService otherMlDsa65Es256 = newAuthService(vectors.get("otherMlDsa65Es256Certificate").asText());
        assertThrows(AuthException.class, () -> otherMlDsa65Es256.parseJwtToken(mlDsa65Es256.get("accessToken").asText()));
        assertThrows(AuthException.class, () -> otherMlDsa65Es256.parseJwtToken(mlDsa65Es256.get("idToken").asText()));

        // a certificate of another algorithm
        assertThrows(AuthException.class, () -> otherMlDsa44.parseJwtToken(mlDsa65Es256.get("accessToken").asText()));
    }
}
