package com.homeexpense.desktop;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Starting the installed program while it is already running brings the first window to the front instead of opening
 * a second copy. Only exists in the installed program, and (like every post) only accepts requests from this
 * program's own address.
 */
@RestController
@ConditionalOnProperty(name = DesktopApp.SWITCH, havingValue = "true")
public class DesktopFocusController {

    @PostMapping("/desktop/focus")
    public ResponseEntity<Void> focus() {
        return DesktopApp.focusWindow() ? ResponseEntity.noContent().build() : ResponseEntity.status(409).build();
    }
}
