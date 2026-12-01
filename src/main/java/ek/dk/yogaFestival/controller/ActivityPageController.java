package ek.dk.yogaFestival.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class ActivityPageController {

    @GetMapping("/login")
    public String loginPage() {
        return "login";
    }

    @GetMapping("/activities")
    public String activitiesPage() {
        return "activities";
    }

    @GetMapping("/")
    public String startPage() {
        return "registration";
    }

    @GetMapping("/registration")
    public String registrationPage() {
        return "registration";
    }

    @GetMapping("/organizer")
    public String organizerPage() {
        return "organizer";
    }
}
