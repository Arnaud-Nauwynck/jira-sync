package fr.an.projectanalysis.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Matches the requests sent from this machine. */
class LoopbackRequestMatcher implements RequestMatcher {

    @Override
    public boolean matches(HttpServletRequest request) {
        try {
            // getRemoteAddr() is a numeric address, so there is no DNS lookup
            return InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }
}
