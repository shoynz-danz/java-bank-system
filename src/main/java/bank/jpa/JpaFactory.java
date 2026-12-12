package bank.jpa;

import bank.db.DbConfig;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

import java.util.HashMap;
import java.util.Map;

// 05.12 этап 7: фабрика EntityManagerFactory из DbConfig
public final class JpaFactory {

    private JpaFactory() {
    }

    public static EntityManagerFactory create(DbConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config не может быть null");
        }
        // для запуска hibernate 6.6.11 на свежих версиях JDK
        System.setProperty("net.bytebuddy.experimental", "true");

        Map<String, Object> props = new HashMap<>();
        props.put("jakarta.persistence.jdbc.url", config.url());
        props.put("jakarta.persistence.jdbc.user", config.user());
        props.put("jakarta.persistence.jdbc.password", config.password());
        return Persistence.createEntityManagerFactory("bank", props);
    }
}