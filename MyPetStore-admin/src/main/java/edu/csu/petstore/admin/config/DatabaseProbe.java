package edu.csu.petstore.admin.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

@Component
public class DatabaseProbe {

    private final DataSource dataSource;
    private final String databaseName;

    public DatabaseProbe(DataSource dataSource,
                         @Value("${mypetstore.database-name}") String databaseName) {
        this.dataSource = dataSource;
        this.databaseName = databaseName;
    }

    public boolean isConnected() {
        try (Connection connection = dataSource.getConnection()) {
            return databaseName.equalsIgnoreCase(connection.getCatalog());
        } catch (SQLException ex) {
            return false;
        }
    }
}
