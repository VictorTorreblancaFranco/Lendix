package pe.lendix.auth;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import reactor.core.publisher.Mono;

/** Reads application users from PostgreSQL and retains a controlled bootstrap fallback. */
public class DatabaseReactiveUserDetailsService implements ReactiveUserDetailsService {
    private final DatabaseClient db;
    private final UserDetails bootstrapUser;

    public DatabaseReactiveUserDetailsService(DatabaseClient db, String username, String password, org.springframework.security.crypto.password.PasswordEncoder encoder) {
        this.db = db;
        this.bootstrapUser = User.withUsername(username).password(encoder.encode(password)).roles("ADMIN").build();
    }

    @Override
    public Mono<UserDetails> findByUsername(String username) {
        return db.sql("SELECT username,password_hash,role,active FROM app_users WHERE username=:username")
                .bind("username", username)
                .fetch().one()
                .map(row -> User.withUsername((String) row.get("username"))
                        .password((String) row.get("password_hash"))
                        .roles(String.valueOf(row.get("role")))
                        .disabled(!Boolean.TRUE.equals(row.get("active")))
                        .build())
                .cast(UserDetails.class)
                .switchIfEmpty(Mono.defer(() -> username.equals(bootstrapUser.getUsername())
                        ? Mono.just(bootstrapUser) : Mono.empty()));
    }
}
