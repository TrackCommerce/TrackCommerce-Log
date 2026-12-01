package school.sptech.relatorio.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Converte um documento XHTML 1.0 + CSS 2.1 em PDF usando OpenHTMLtoPDF (PDFBox).
 */
public class PdfGeneratorService {

    public byte[] gerarPdf(String xhtml) throws IOException {
        try (ByteArrayOutputStream saida = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.withHtmlContent(xhtml, null);
            builder.toStream(saida);
            builder.run();
            return saida.toByteArray();
        }
    }
}
