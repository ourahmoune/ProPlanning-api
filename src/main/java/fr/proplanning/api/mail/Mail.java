package fr.proplanning.api.mail;

import java.util.UUID;

record Mail(UUID companyId, String to, String subject, String body, boolean keepInHistory) {
}
