package club.birding;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class Api {
    private final ClubService club; private final JdbcTemplate db; private final PasswordEncoder encoder;
    public Api(ClubService club, JdbcTemplate db, PasswordEncoder encoder) { this.club=club;this.db=db;this.encoder=encoder; }
    public record Register(@Pattern(regexp="[a-zA-Z0-9_]{3,40}") String username,
                           @NotNull @Size(min=10,max=64) String password) {}
    public record CreateOuting(@NotBlank @Size(max=100) String title, @NotBlank @Size(max=200) String location,
        @NotNull @Size(max=2000) String description, @Min(1) @Max(200) int capacity,
        @NotNull LocalDateTime startsAt, @NotNull LocalDateTime deadline) {}
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken token) { return Map.of("token",token.getToken(),"headerName",token.getHeaderName()); }
    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public void register(@Valid @RequestBody Register x) {
        if (x.username()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"用户名不能为空");
        if (x.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"密码 UTF-8 编码不可超过 72 字节");
        try { db.update("insert into app_user(username,password_hash,role) values(?,?,'MEMBER')",x.username(),encoder.encode(x.password())); }
        catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"用户名已存在"); }
    }
    @GetMapping("/me") public Object me(Principal p) { return club.user(p.getName()); }
    @GetMapping("/outings") public Object outings(@RequestParam(defaultValue="0") int page) {
        if(page<0 || page>10000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"页码无效"); return club.outings(page);
    }
    @PostMapping("/outings") @ResponseStatus(HttpStatus.CREATED)
    public void create(Principal p,@Valid @RequestBody CreateOuting x) { club.create(p.getName(),x); }
    @GetMapping("/bookings") public Object mine(Principal p) { return club.mine(p.getName()); }
    @PostMapping("/outings/{id}/join") public Object join(@PathVariable long id,Principal p) { return Map.of("status",club.join(id,p.getName())); }
    @PostMapping("/outings/{id}/cancel-booking") public void cancel(@PathVariable long id,Principal p) { club.cancel(id,p.getName()); }
    @PostMapping("/outings/{id}/cancel") public void cancelOuting(@PathVariable long id,Principal p) { club.cancelOuting(id,p.getName()); }
    @GetMapping("/outings/{id}/roster") public Object roster(@PathVariable long id,Principal p) { return club.roster(id,p.getName()); }
    @PostMapping("/outings/{id}/check-in/{bookingId}") public void checkIn(@PathVariable long id,@PathVariable long bookingId,Principal p) { club.checkIn(id,bookingId,p.getName()); }
}
