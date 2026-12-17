package pe.lendix.auth;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import reactor.core.publisher.Mono;

import java.util.Map;

/** Reads the allow-listed administrator accounts from PostgreSQL with a controlled bootstrap fallback. */
public class DatabaseReactiveUserDetailsService implements ReactiveUserDetailsService {
    private final DatabaseClient db;
    private final Map<String, UserDetails> bootstrapUsers;

    public DatabaseReactiveUserDetailsService(DatabaseClient db, Map<String, UserDetails> bootstrapUsers) {
        this.db = db;
        this.bootstrapUsers = Map.copyOf(bootstrapUsers);
    }

    @Override
    public Mono<UserDetails> findByUsername(String username) {
        if (!bootstrapUsers.containsKey(username)) {
            return Mono.empty();
        }
        return db.sql("SELECT username,password_hash,role,active FROM app_users WHERE username=:username")
                .bind("username", username)
                .fetch().one()
                .map(row -> User.withUsername((String) row.get("username"))
                        .password((String) row.get("password_hash"))
                        .roles(String.valueOf(row.get("role")))
                        .disabled(!Boolean.TRUE.equals(row.get("active")))
                        .build())
                .cast(UserDetails.class)
                .switchIfEmpty(Mono.just(bootstrapUsers.get(username)));
    }
}
