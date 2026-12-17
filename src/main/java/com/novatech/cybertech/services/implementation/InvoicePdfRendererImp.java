package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.services.core.InvoicePdfRenderer;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;

/**
 * See {@link InvoicePdfRenderer}. The template is XHTML (openhtmltopdf parses XML) rendered by the
 * application's Thymeleaf engine; the DejaVu Sans fonts are embedded so that {@code €} and the
 * accents print the same on every viewer.
 */
@Service
@RequiredArgsConstructor
public class InvoicePdfRendererImp implements InvoicePdfRenderer {

    static final String TEMPLATE = "pdf/invoice";
    private static final String INVOICE_VARIABLE = "invoice";
    private static final String FONT_FAMILY = "DejaVu Sans";
    private static final String REGULAR_FONT = "fonts/DejaVuSans.ttf";
    private static final String BOLD_FONT = "fonts/DejaVuSans-Bold.ttf";
    private static final int REGULAR_WEIGHT = 400;
    private static final int BOLD_WEIGHT = 700;

    private final SpringTemplateEngine templateEngine;

    @Override
    public byte[] render(final InvoiceEntity invoice) {
        final Context context = new Context(Locale.FRANCE);
        context.setVariable(INVOICE_VARIABLE, invoice);
        final String html = templateEngine.process(TEMPLATE, context);

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.useFastMode();
        builder.withHtmlContent(html, null);
        builder.useFont(() -> open(REGULAR_FONT), FONT_FAMILY, REGULAR_WEIGHT, BaseRendererBuilder.FontStyle.NORMAL, true);
        builder.useFont(() -> open(BOLD_FONT), FONT_FAMILY, BOLD_WEIGHT, BaseRendererBuilder.FontStyle.NORMAL, true);
        builder.toStream(out);
        try {
            builder.run();
        } catch (IOException e) {
            throw new UncheckedIOException("PDF rendering of invoice " + invoice.getNumber() + " failed", e);
        }
        return out.toByteArray();
    }

    private static java.io.InputStream open(final String font) {
        try {
            return new ClassPathResource(font).getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException("Font " + font + " missing from the classpath", e);
        }
    }
}
