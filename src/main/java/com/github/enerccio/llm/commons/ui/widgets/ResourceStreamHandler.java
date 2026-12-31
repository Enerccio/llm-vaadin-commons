package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.service.ResourceService;
import com.github.enerccio.llm.commons.utils.ByteRange;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.streams.DownloadEvent;
import com.vaadin.flow.server.streams.DownloadHandler;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Streams the file of a resource, external or not, from the disk, and answers HTTP range requests, so a browser can seek in a
 * big video or audio file:
 * <pre>
 * Element video = new Element("video");
 * video.setAttribute("controls", true);
 * video.setAttribute("src", new ResourceStreamHandler(resource.getUuid()));
 * </pre>
 * The right to the resource is checked again at every request ({@link ResourceService#findForReader}): the user's own resource,
 * or one of the published object named by {@code sharedUuid}. The answer is {@code 404} when there is none, or its file is not
 * available. Video, audio and pictures are shown in the page, any other type (a page, an SVG, which could run scripts) is always
 * a download.
 */
@Configurable(preConstruction = true)
public class ResourceStreamHandler implements DownloadHandler {

    private static final Logger log = LoggerFactory.getLogger(ResourceStreamHandler.class);
    private static final int BUFFER = 64 * 1024;

    @Autowired
    private ResourceService resourceService;

    private final String resourceUuid;
    private final String sharedUuid;
    private boolean download;

    /** Streams a resource of the current user. */
    public ResourceStreamHandler(String resourceUuid) {
        this(resourceUuid, null);
    }

    /** Streams a resource of the current user, or one linked to the published object (a book) they may view. */
    public ResourceStreamHandler(String resourceUuid, String sharedUuid) {
        this.resourceUuid = resourceUuid;
        this.sharedUuid = sharedUuid;
    }

    /** Makes the browser save the file, whatever its type is. */
    public ResourceStreamHandler asDownload() {
        download = true;
        return this;
    }

    /** A picture is shown whether the control around it is enabled or not (the hidden tab of a tab sheet is disabled); the right is checked anyway. */
    @Override
    public DisabledUpdateMode getDisabledUpdateMode() {
        return DisabledUpdateMode.ALWAYS;
    }

    /** What a window shows behind a modal one is still seen. */
    @Override
    public boolean isAllowInert() {
        return true;
    }

    @Override
    public void handleDownloadRequest(DownloadEvent event) throws IOException {
        VaadinResponse response = event.getResponse();
        Resource resource;
        File file;
        try {
            resource = resourceService.findForReader(resourceUuid, sharedUuid);
            file = resource == null || resource.getPath() == null ? null : resourceService.getResourceFile(resource);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        }
        if (file == null || !file.isFile()) {
            response.sendError(404, "The file is not available");
            return;
        }

        try (SeekableByteChannel channel = Files.newByteChannel(file.toPath())) {
            long size = channel.size();
            String tag = "\"" + Long.toHexString(size) + "-" + Long.toHexString(file.lastModified()) + "\"";
            // the part belongs to the file the browser has the beginning of, else it gets the whole new one
            String condition = event.getRequest().getHeader("If-Range");
            ByteRange range = condition == null || condition.equals(tag)
                    ? ByteRange.parse(event.getRequest().getHeader("Range"), size) : null;

            response.setHeader("Accept-Ranges", "bytes");
            response.setHeader("ETag", tag);
            // the right is checked every time
            response.setHeader("Cache-Control", "private, no-cache");
            response.setHeader("X-Content-Type-Options", "nosniff");
            if (range == ByteRange.UNSATISFIABLE) {
                response.setHeader("Content-Range", "bytes */" + size);
                // not sendError: the server drops the header with it
                response.setStatus(416);
                response.setContentLength(0);
                return;
            }

            String name = StringUtils.defaultIfBlank(resource.getOriginalName(), resource.getUuid())
                    .replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
            String type = StringUtils.defaultIfBlank(resource.getMimeType(), "application/octet-stream");
            if (download || !isShown(type)) {
                event.setFileName(name);
            } else {
                event.inline(name);
            }
            event.setContentType(type);
            if (range == null) {
                range = new ByteRange(0, size - 1);
            } else {
                response.setStatus(206);
                response.setHeader("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + size);
            }
            event.setContentLength(range.length());
            if (!"HEAD".equals(event.getRequest().getMethod())) {
                copy(channel, range, event.getOutputStream());
            }
        }
    }

    private static boolean isShown(String type) {
        String lower = type.toLowerCase(Locale.ROOT);
        return lower.startsWith("video/") || lower.startsWith("audio/") || lower.startsWith("image/") && !lower.contains("svg");
    }

    private void copy(SeekableByteChannel channel, ByteRange range, OutputStream out) throws IOException {
        channel.position(range.start());
        ByteBuffer buffer = ByteBuffer.allocate(BUFFER);
        long left = range.length();
        while (left > 0) {
            buffer.clear().limit((int) Math.min(BUFFER, left));
            int read = channel.read(buffer);
            if (read < 0) {
                throw new IOException("The file is shorter than it was");
            }
            try {
                out.write(buffer.array(), 0, read);
            } catch (IOException e) {
                // the browser has what it wants (it seeks, or the player is gone)
                log.debug("The browser closed the stream of the resource {}", resourceUuid, e);
                return;
            }
            left -= read;
        }
    }
}
