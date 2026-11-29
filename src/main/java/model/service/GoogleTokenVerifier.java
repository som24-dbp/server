package model.service;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class GoogleTokenVerifier {

    private static final URI GOOGLE_KEYS_URL =
            URI.create("https://www.googleapis.com/oauth2/v3/certs");
    private static final Pattern MAX_AGE =
            Pattern.compile("(?:^|,)\\s*max-age=(\\d+)", Pattern.CASE_INSENSITIVE);

    private final String clientId;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private JsonNode keys;
    private Instant keysExpireAt = Instant.EPOCH;

    public GoogleTokenVerifier(String clientId) {
        this.clientId = clientId;
    }

    public JsonNode verify(String token)
            throws IOException, InterruptedException, GeneralSecurityException {

        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            throw invalidToken();
        }

        JsonNode header = decodeJson(parts[0]);
        String kid = header.path("kid").asText();
        if (!"RS256".equals(header.path("alg").asText())
                || kid.isBlank() || header.has("crit")) {
            throw invalidToken();
        }

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(findPublicKey(kid));
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));

        try {
            if (!verifier.verify(Base64.getUrlDecoder().decode(parts[2]))) {
                throw invalidToken();
            }
        } catch (SignatureException e) {
            throw invalidToken();
        }

        JsonNode claims = decodeJson(parts[1]);
        String issuer = claims.path("iss").asText();
        JsonNode expires = claims.path("exp");
        String sub = claims.path("sub").asText();
        String email = claims.path("email").asText();

        if ((!issuer.equals("https://accounts.google.com")
                && !issuer.equals("accounts.google.com"))
                || !clientId.equals(claims.path("aud").asText())
                || !expires.isIntegralNumber()
                || !expires.canConvertToLong()
                || expires.asLong() <= Instant.now().getEpochSecond()
                || sub.isBlank()
                || sub.length() > 255
                || email.isBlank()
                || email.getBytes(StandardCharsets.UTF_8).length > 255
                || !claims.path("email_verified").isBoolean()
                || !claims.path("email_verified").asBoolean()) {
            throw invalidToken();
        }

        return claims;
    }

    private PublicKey findPublicKey(String kid)
            throws IOException, InterruptedException, GeneralSecurityException {
        for (JsonNode key : getGoogleKeys()) {
            if (kid.equals(key.path("kid").asText())
                    && "RSA".equals(key.path("kty").asText())
                    && "RS256".equals(key.path("alg").asText())) {
                Base64.Decoder decoder = Base64.getUrlDecoder();
                BigInteger modulus = new BigInteger(1, decoder.decode(key.path("n").asText()));
                BigInteger exponent = new BigInteger(1, decoder.decode(key.path("e").asText()));
                return KeyFactory.getInstance("RSA")
                        .generatePublic(new RSAPublicKeySpec(modulus, exponent));
            }
        }
        throw invalidToken();
    }

    private synchronized JsonNode getGoogleKeys() throws IOException, InterruptedException {
        if (keys != null && Instant.now().isBefore(keysExpireAt)) {
            return keys;
        }

        HttpRequest request = HttpRequest.newBuilder(GOOGLE_KEYS_URL)
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new IOException("구글 공개키를 가져오지 못했습니다.");
        }

        JsonNode downloadedKeys = mapper.readTree(response.body()).path("keys");
        if (!downloadedKeys.isArray() || downloadedKeys.isEmpty()) {
            throw new IOException("구글 공개키 응답이 올바르지 않습니다.");
        }

        Matcher matcher = MAX_AGE.matcher(response.headers()
                .firstValue("Cache-Control").orElse(""));
        long maxAge = matcher.find() ? Long.parseLong(matcher.group(1)) : 60;

        keys = downloadedKeys;
        keysExpireAt = Instant.now().plusSeconds(maxAge);
        return keys;
    }

    private JsonNode decodeJson(String part) {
        try {
            JsonNode json = mapper.readTree(Base64.getUrlDecoder().decode(part));
            if (json == null || !json.isObject()) {
                throw invalidToken();
            }
            return json;
        } catch (IOException e) {
            throw invalidToken();
        }
    }

    private IllegalArgumentException invalidToken() {
        return new IllegalArgumentException("유효하지 않은 구글 ID 토큰입니다.");
    }
}