package com.mypetstore.auth;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class LoginController {
    private final LoginReturnTargets returnTargets;

    LoginController(LoginReturnTargets returnTargets) {
        this.returnTargets = returnTargets;
    }

    @GetMapping("/login")
    public String showLogin(HttpServletRequest request, @RequestParam(required = false) String returnTo) {
        returnTargets.rememberPublicTarget(request, returnTo);
        return "Login";
    }

    @GetMapping("/logout")
    public ResponseEntity<Void> rejectGetLogout() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build();
    }
}
