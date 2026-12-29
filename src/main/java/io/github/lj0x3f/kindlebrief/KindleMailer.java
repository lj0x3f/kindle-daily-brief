package io.github.lj0x3f.kindlebrief;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Sends an EPUB to one Send-to-Kindle address. */
@Component
public class KindleMailer {

    private final JavaMailSender sender;
    private final BriefProperties.Delivery delivery;

    public KindleMailer(JavaMailSender sender, BriefProperties properties) {
        this.sender = sender;
        this.delivery = properties.delivery();
    }

    public void send(String recipient, String fileName, byte[] epub) throws MessagingException {
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        helper.setFrom(delivery.from());
        helper.setTo(recipient);
        helper.setSubject(fileName.replace(".epub", ""));
        helper.setText("Your daily brief is attached.");
        helper.addAttachment(fileName, new ByteArrayResource(epub), "application/epub+zip");
        sender.send(message);
    }
}
