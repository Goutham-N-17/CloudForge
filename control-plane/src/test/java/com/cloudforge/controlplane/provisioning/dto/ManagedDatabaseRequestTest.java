package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.exception.InvalidProvisioningRequestException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest.MAX_STORAGE_BYTES;
import static com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest.MEBIBYTE;
import static com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest.MIN_STORAGE_BYTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagedDatabaseRequestTest {

    private static final UUID KEY = UUID.randomUUID();

    @Test
    void shouldAcceptTheBoundsOfTheCapacity() {

        assertThat(request("shop", "orders", MIN_STORAGE_BYTES)
                .storageBytes()).isEqualTo(33_554_432L);
        assertThat(request("shop", "orders", MAX_STORAGE_BYTES)
                .storageBytes()).isEqualTo(10_737_418_240L);
    }

    @ParameterizedTest
    @ValueSource(longs = {
            Long.MIN_VALUE,
            -MEBIBYTE,
            0,
            MIN_STORAGE_BYTES - MEBIBYTE,
            MIN_STORAGE_BYTES + 1,
            MAX_STORAGE_BYTES + MEBIBYTE,
            Long.MAX_VALUE
    })
    void shouldRejectOtherCapacity(long storageBytes) {

        assertThatThrownBy(() ->
                request("shop", "orders", storageBytes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("storageBytes must be a multiple of 1 MiB"
                        + " from 33554432 to 10737418240");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "Orders",
            "orders_1",
            "-orders",
            "orders-",
            "orders\"; DROP DATABASE postgres; --",
            "orders\n",
            "\u00fcber"
    })
    void shouldRejectNamesWithOtherCharacters(String name) {

        assertThatThrownBy(() ->
                new ManagedDatabaseCreateRequest(name, MIN_STORAGE_BYTES)
                        .toRequest(KEY, "shop"))
                .isInstanceOf(InvalidProvisioningRequestException.class)
                .hasMessageStartingWith("A name needs 1 to 63");

        assertThatThrownBy(() ->
                request(name, "orders", MIN_STORAGE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRequireACapacity() {

        assertThatThrownBy(() ->
                new ManagedDatabaseCreateRequest("orders", null)
                        .toRequest(KEY, "shop"))
                .isInstanceOf(InvalidProvisioningRequestException.class)
                .hasMessage("storageBytes is required");
    }

    @Test
    void shouldFingerprintEverythingExceptTheKey() {

        ManagedDatabaseRequest request =
                request("shop", "orders", MIN_STORAGE_BYTES);

        assertThat(new ManagedDatabaseRequest(
                UUID.randomUUID(),
                "shop",
                "orders",
                MIN_STORAGE_BYTES
        ).fingerprint()).isEqualTo(request.fingerprint());

        assertThat(List.of(
                request.fingerprint(),
                request("shop-2", "orders", MIN_STORAGE_BYTES)
                        .fingerprint(),
                request("shop", "orders-2", MIN_STORAGE_BYTES)
                        .fingerprint(),
                request("shop", "orders", MIN_STORAGE_BYTES + MEBIBYTE)
                        .fingerprint()
        ))
                .doesNotHaveDuplicates()
                .allMatch(value -> value.matches("[0-9a-f]{64}"));
    }

    private static ManagedDatabaseRequest request(
            String project,
            String name,
            long storageBytes
    ) {
        return new ManagedDatabaseRequest(
                KEY,
                project,
                name,
                storageBytes
        );
    }
}
