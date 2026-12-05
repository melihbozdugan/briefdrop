package com.example.briefdrop.service;

/**
 * Outcome of an AI verification pass on a submitted brief item.
 *
 * @param status               either {@code "APPROVED"} or {@code "NEEDS_FIX"}
 * @param feedback             human readable explanation of the verdict
 * @param suggestedEmailMessage suggested message the agency can send to the client
 */
public record AiVerificationResult(String status, String feedback, String suggestedEmailMessage) {
}
