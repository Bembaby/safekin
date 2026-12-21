package dev.safekin.service.identity;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record DeviceKey(
        @NotNull @Pattern(regexp = "EC") String kty,
        @NotNull @Pattern(regexp = "P-256") String crv,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String x,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String y) {
    public ECKey jwk() {
        try {
            if (!"EC".equals(kty) || !"P-256".equals(crv) || !canonical(x) || !canonical(y))
                throw Failure.invalid();
            return new ECKey.Builder(Curve.P_256, new Base64URL(x), new Base64URL(y)).build();
        } catch (IllegalArgumentException ex) {
            throw Failure.invalid();
        }
    }

    private static boolean canonical(String value) {
        return value != null
                && value.length() == 43
                && Bytes.encode(new Base64URL(value).decode()).equals(value);
    }

    String storage() {
        jwk();
        return x + "." + y;
    }

    public String fingerprint() {
        jwk();
        return Bytes.digest("{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\"" + x + "\",\"y\":\"" + y + "\"}");
    }

    static DeviceKey restore(String key) {
        String[] xy = key.split("\\.", -1);
        if (xy.length != 2) throw Failure.internal();
        return new DeviceKey("EC", "P-256", xy[0], xy[1]);
    }
}
