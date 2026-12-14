package com.example.briefdrop.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Turns a container-level multipart overflow into a friendly redirect instead
 * of the default white-label 500 page.
 */
@ControllerAdvice
public class UploadExceptionHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String handleMaxUploadSize(MaxUploadSizeExceededException exception,
                                      HttpServletRequest request,
                                      RedirectAttributes redirect) {
        redirect.addFlashAttribute("error",
            "The uploaded file is too large. Please use a file smaller than the allowed limit.");

        String uri = request.getRequestURI();
        if (uri != null && (uri.startsWith("/portal/") || uri.startsWith("/p/"))) {
            return "redirect:" + uri;
        }
        return "redirect:/app/projects";
    }
}
