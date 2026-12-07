package com.test.test.sheetmusic.common;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * PDF 한 쪽을 이미지로 렌더하는 공용 부품 — 1쪽 PNG 미리보기({@code EditionFileService})와
 * 쪽 이미지 API({@code EditionPageService})가 같이 쓴다.
 *
 * <p>PDF 는 항상 {@link RandomAccessReadBufferedFile}(파일을 쪽 단위로 읽음)로 연다 — 100~200MB 짜리를
 * {@code byte[]} 로 올리지 않기 위해서다(03 §33-3).
 */
public final class PdfPageRenderer {

    private PdfPageRenderer() {
    }

    /** 파일을 메모리에 통째로 올리지 않고 연다. 호출자가 닫는다. */
    public static PDDocument open(Path pdf) throws IOException {
        return Loader.loadPDF(new RandomAccessReadBufferedFile(pdf.toFile()));
    }

    /** 고정 dpi 로 한 쪽(0부터)을 RGB 로 렌더한다. */
    public static BufferedImage renderAtDpi(PDDocument document, int pageIndex, int dpi) throws IOException {
        return new PDFRenderer(document).renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
    }

    /**
     * 폭 {@code maxWidth}·높이 {@code maxHeight} 상자에 <b>꽉 차게</b> 렌더한다 — 작은 쪽이 배율을 정한다.
     *
     * <p><b>배율 상한(1.0)을 두지 않는다</b>(2026-11-27 정정, 03 §33-2a). PDF 쪽 크기는 <b>포인트(72dpi 기준)</b>지
     * 래스터 해상도가 아니다 — A4 가 595pt 라고 해서 원본이 595px 인 것이 아니다. 조판본은 벡터라 원본 해상도가
     * 없고(배율을 올려도 열화가 없다), 스캔본의 내장 이미지는 쪽 포인트보다 훨씬 크다(실측 6154px / 720pt = 8.5배).
     * 상한 1.0 은 "업스케일 금지"가 아니라 <b>72dpi 로 고정</b>하는 것이어서, 크게 보기가 썸네일과 같아졌다.
     *
     * <p>비트맵 크기는 {@code maxWidth × maxHeight} 로 묶이므로 상한이 없어도 메모리·CPU 는 유계다.
     *
     * @param pageIndex 0부터
     */
    public static BufferedImage renderFit(PDDocument document, int pageIndex, int maxWidth, int maxHeight)
            throws IOException {
        PDPage page = document.getPage(pageIndex);
        PDRectangle box = page.getCropBox();
        float width = box.getWidth();
        float height = box.getHeight();
        int rotation = ((page.getRotation() % 360) + 360) % 360;
        if (rotation == 90 || rotation == 270) {
            float swap = width;
            width = height;
            height = swap;
        }
        float scale = 1.0f;
        if (width > 0 && height > 0) {
            scale = Math.min(maxWidth / width, maxHeight / height);
        }
        return new PDFRenderer(document).renderImage(pageIndex, scale, ImageType.RGB);
    }

    /** RGB 이미지를 JPEG 로 인코딩한다(품질 0~1). */
    public static byte[] toJpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             MemoryCacheImageOutputStream imageOut = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(imageOut);
            writer.write(null, new IIOImage(image, null, null), param);
            imageOut.flush();
            return out.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
