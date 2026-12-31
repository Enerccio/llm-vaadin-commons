package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.ResourceService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Mode;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.StorageLocation;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.vaadin.flow.server.streams.DownloadEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The answers of {@link ResourceStreamHandler} to the requests of a player: the whole file, a part of it, and who gets nothing. */
class ResourceStreamHandlerTest extends PlatformTestBase {

    private static final String CONTENT = "0123456789";

    @Autowired
    private StorageLocationService locations;

    @Autowired
    private ResourceService resourceService;

    @TempDir
    Path disk;

    private User admin;
    private User user;
    private StorageLocation location;
    private Resource video;

    @BeforeEach
    void setUp() throws Exception {
        user = createUser();
        admin = loginAdmin();
        Files.writeString(disk.resolve("clip.mp4"), CONTENT);
        Files.writeString(disk.resolve("page.html"), "<script>alert(1)</script>");
        location = locations.save(new StorageLocation(null, uniqueName("movies"), disk.toString(), Mode.LINKED, List.of(user.getUuid())));
        loginAs(user);
        video = locations.attach(location.id(), "clip.mp4");
    }

    @AfterEach
    void removeLocation() throws Exception {
        loginAs(admin);
        locations.delete(location.id());
    }

    private static MockHttpServletResponse request(ResourceStreamHandler handler, String... headers) throws Exception {
        return request("GET", handler, headers);
    }

    private static MockHttpServletResponse request(String method, ResourceStreamHandler handler, String... headers) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/");
        for (int i = 0; i < headers.length; i += 2) {
            request.addHeader(headers[i], headers[i + 1]);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.handleDownloadRequest(new DownloadEvent(new VaadinServletRequest(request, null), new VaadinServletResponse(response, null),
                null, new Element("video")));
        return response;
    }

    /** The hidden tab of a tab sheet is disabled and what is behind a modal window is inert: their pictures are asked for all the same. */
    @Test
    void aDisabledOrCoveredElementGetsItsFile() {
        ResourceStreamHandler handler = new ResourceStreamHandler(video.getUuid());
        assertThat(handler.getDisabledUpdateMode()).isEqualTo(com.vaadin.flow.dom.DisabledUpdateMode.ALWAYS);
        assertThat(handler.isAllowInert()).isTrue();
    }

    @Test
    void wholeFileSaysThatPartsMayBeAskedFor() throws Exception {
        MockHttpServletResponse response = request(new ResourceStreamHandler(video.getUuid()));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(CONTENT);
        assertThat(response.getContentLengthLong()).isEqualTo(10);
        assertThat(response.getContentType()).isEqualTo("video/mp4");
        assertThat(response.getHeader("Accept-Ranges")).isEqualTo("bytes");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("Content-Disposition")).startsWith("inline");
    }

    @Test
    void partOfTheFile() throws Exception {
        ResourceStreamHandler handler = new ResourceStreamHandler(video.getUuid());

        MockHttpServletResponse middle = request(handler, "Range", "bytes=2-4");
        assertThat(middle.getStatus()).isEqualTo(206);
        assertThat(middle.getHeader("Content-Range")).isEqualTo("bytes 2-4/10");
        assertThat(middle.getContentLengthLong()).isEqualTo(3);
        assertThat(middle.getContentAsString()).isEqualTo("234");

        assertThat(request(handler, "Range", "bytes=7-").getContentAsString()).isEqualTo("789");
        assertThat(request(handler, "Range", "bytes=-2").getContentAsString()).isEqualTo("89");

        MockHttpServletResponse behind = request(handler, "Range", "bytes=10-");
        assertThat(behind.getStatus()).isEqualTo(416);
        assertThat(behind.getHeader("Content-Range")).isEqualTo("bytes */10");
        assertThat(behind.getContentAsByteArray()).isEmpty();
    }

    @Test
    void partOfAChangedFileIsTheWholeNewOne() throws Exception {
        ResourceStreamHandler handler = new ResourceStreamHandler(video.getUuid());
        String tag = request(handler).getHeader("ETag");

        assertThat(request(handler, "Range", "bytes=2-4", "If-Range", tag).getStatus()).isEqualTo(206);
        Files.writeString(disk.resolve("clip.mp4"), CONTENT + CONTENT);
        MockHttpServletResponse changed = request(handler, "Range", "bytes=2-4", "If-Range", tag);
        assertThat(changed.getStatus()).isEqualTo(200);
        assertThat(changed.getContentLengthLong()).isEqualTo(20);
    }

    @Test
    void headHasNoContent() throws Exception {
        MockHttpServletResponse response = request("HEAD", new ResourceStreamHandler(video.getUuid()));
        assertThat(response.getContentLengthLong()).isEqualTo(10);
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @Test
    void bigFileIsStreamedInParts() throws Exception {
        byte[] big = new byte[300_000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) i;
        }
        Files.write(disk.resolve("big.mp4"), big);
        ResourceStreamHandler handler = new ResourceStreamHandler(locations.attach(location.id(), "big.mp4").getUuid());

        assertThat(request(handler).getContentAsByteArray()).isEqualTo(big);
        assertThat(request(handler, "Range", "bytes=1000-250999").getContentAsByteArray())
                .isEqualTo(java.util.Arrays.copyOfRange(big, 1000, 251_000));
    }

    @Test
    void ordinaryResourceIsStreamedToo() throws Exception {
        Resource text = resourceService.upload("note.txt", CONTENT.getBytes(StandardCharsets.UTF_8), "text/plain");
        MockHttpServletResponse response = request(new ResourceStreamHandler(text.getUuid()), "Range", "bytes=0-0");
        assertThat(response.getStatus()).isEqualTo(206);
        assertThat(response.getContentAsString()).isEqualTo("0");
    }

    @Test
    void onlyMediaIsShownInThePage() throws Exception {
        Resource page = locations.attach(location.id(), "page.html");
        assertThat(request(new ResourceStreamHandler(page.getUuid())).getHeader("Content-Disposition")).startsWith("attachment");
        assertThat(request(new ResourceStreamHandler(video.getUuid()).asDownload()).getHeader("Content-Disposition")).startsWith("attachment");
    }

    @Test
    void nothingForOthersAndForAMissingFile() throws Exception {
        ResourceStreamHandler handler = new ResourceStreamHandler(video.getUuid());
        loginAs(createUser());
        assertThat(request(handler).getStatus()).isEqualTo(404);
        assertThat(request(new ResourceStreamHandler(video.getUuid(), "some book")).getStatus()).isEqualTo(404);

        loginAs(user);
        assertThat(request(handler).getStatus()).isEqualTo(200);
        Files.delete(disk.resolve("clip.mp4"));
        assertThat(request(handler).getStatus()).isEqualTo(404);
    }
}
