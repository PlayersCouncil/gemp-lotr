package com.gempukku.lotro.db;

import com.gempukku.lotro.common.AppConfig;
import com.gempukku.lotro.db.converters.LocalDateConverter;
import org.apache.commons.dbcp2.ConnectionFactory;
import org.apache.commons.dbcp2.DriverManagerConnectionFactory;
import org.apache.commons.dbcp2.PoolableConnectionFactory;
import org.apache.commons.dbcp2.PoolingDataSource;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.sql2o.Sql2o;
import org.sql2o.converters.Converter;
import org.sql2o.quirks.NoQuirks;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

public class DbAccess {
    private final DataSource _dataSource;
    private final Sql2o _sql2o;

    public DbAccess() {
        this(AppConfig.getProperty("db.connection.url"), AppConfig.getProperty("db.connection.username"), AppConfig.getProperty("db.connection.password"), false);
    }

    public DbAccess(String url, String user, String pass, boolean batch) {
        try {
            Class.forName(AppConfig.getProperty("db.connection.class"));
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("Couldn't find the DB driver", e);
        }

        _dataSource = setupDataSource(url, user, pass, batch);

        // One Sql2o for the life of this DbAccess.  sql2o keeps the mapping it works out for each mapped query in a
        // static cache keyed in part on the quirks object, and never drops an entry; a Sql2o (and quirks object)
        // made per call gives every mapped query a key of its own, so the cache grows by one entry per query until
        // the heap is full.  Sql2o is thread-safe and holds no connection: each open() or beginTransaction() takes
        // one from the pool.
        _sql2o = new Sql2o(_dataSource, new NoQuirks(CustomMappers));
    }

    public static final Map<Class, Converter> CustomMappers = new HashMap<>() {{
       put(LocalDate.class, new LocalDateConverter());
    }};

    public Sql2o openDB() {
        return _sql2o;
    }

    public DataSource getDataSource() {
        return _dataSource;
    }

    private DataSource setupDataSource(String connectURI, String user, String pass, Boolean batch) {
        //
        // First, we'll create a ConnectionFactory that the
        // pool will use to create Connections.
        // We'll use the DriverManagerConnectionFactory,
        // using the connect string passed in the command line
        // arguments.
        //
        Properties props = new Properties() {{
            setProperty("user", user);
            setProperty("password", pass);
            setProperty("rewriteBatchedStatements", batch.toString().toLowerCase());
            setProperty("innodb_autoinc_lock_mode", "2");
        }};
        ConnectionFactory connectionFactory =
                new DriverManagerConnectionFactory(connectURI, props);

        //
        // Next we'll create the PoolableConnectionFactory, which wraps
        // the "real" Connections created by the ConnectionFactory with
        // the classes that implement the pooling functionality.
        //
        var poolableConnectionFactory = new PoolableConnectionFactory(connectionFactory, null);
        poolableConnectionFactory.setDefaultAutoCommit(true);
        poolableConnectionFactory.setDefaultReadOnly(false);
        poolableConnectionFactory.setValidationQuery(AppConfig.getProperty("db.connection.validateQuery"));

        //
        // Now we'll need a ObjectPool that serves as the
        // actual pool of connections.
        //
        // We'll use a GenericObjectPool instance, although
        // any ObjectPool implementation will suffice.
        //
        var connectionPool = new GenericObjectPool<>(poolableConnectionFactory);
        connectionPool.setTestOnBorrow(true);

        // Set the factory's pool property to the owning pool
        poolableConnectionFactory.setPool(connectionPool);

        //
        // Finally, we create the PoolingDriver itself,
        // passing in the object pool we created.
        //

        return new PoolingDataSource(connectionPool);
    }
}
