package club.birding;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean UserDetailsService users(JdbcTemplate db) {
        return name -> db.query("select * from app_user where username=?", (rs, n) ->
            User.withUsername(rs.getString("username")).password(rs.getString("password_hash"))
                .roles(rs.getString("role")).build(), name).stream().findFirst()
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在"));
    }
    @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a
            .requestMatchers("/", "/index.html", "/app.js", "/style.css", "/api/csrf", "/api/register").permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/outings").permitAll()
            .anyRequest().authenticated())
            .formLogin(f -> f.loginProcessingUrl("/api/login")
                .successHandler((req, res, auth) -> res.setStatus(204))
                .failureHandler((req, res, err) -> res.sendError(401, "登录失败")))
            .logout(l -> l.logoutUrl("/api/logout").logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
            .exceptionHandling(e -> e.authenticationEntryPoint((req, res, err) -> res.sendError(401)))
            .build();
    }
}
