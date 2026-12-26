package com.aisafe.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.Date;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Com aisafe.security.mode=legacy, os tokens do auth-service e as permissões do P2 continuam iguais. */
@SpringBootTest(properties = {"aisafe.security.mode=legacy",
        "aisafe.jwt.secret=" + LegacySecurityModeTest.SECRET})
@ActiveProfiles("test")
class LegacySecurityModeTest {

    static final String SECRET = "segredo-de-teste-com-pelo-menos-32-bytes";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "{0} GET {1} -> {2}")
    @CsvSource({
            "ATCC,             /api/routes/active/sorted,        200",
            "ATCC,             /api/airports/statistics/busiest, 403",
            "BACKOFFICE,       /api/airports/statistics/busiest, 200",
            "BACKOFFICE,       /api/routes/active/sorted,        403",
            "SERVICE,          /api/airports/grouped,            200",
            "MAINTENANCE_TECH, /api/airports/grouped,            403",
    })
    void permissoesDoP2(String role, String url, int expected) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .issuer("aisafe-auth-service").subject("u").claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build());
        jwt.sign(new MACSigner(SECRET));
        mvc.perform(get(url).header("Authorization", "Bearer " + jwt.serialize())).andExpect(status().is(expected));
    }
}
