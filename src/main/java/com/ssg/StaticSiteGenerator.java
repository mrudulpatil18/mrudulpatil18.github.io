package com.ssg;

import com.ssmp.parser.MarkdownParser;
import com.ssmp.renderer.HTMLRenderer;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public class StaticSiteGenerator {
    private static final String SITE_URL = "https://mrudulpatil18.github.io";
    private static final String SITE_AUTHOR = "Mrudul Patil";
    private static final String DEFAULT_DESCRIPTION = "Notes on systems, software engineering, and learning from first principles.";

    private final String outputDir;
    private final String currentYear;

    private record PostData(
            String slug,
            String title,
            String date,
            String description,
            String markdownBody
    ) {}

    public StaticSiteGenerator(String outputDir) {
        this.outputDir = outputDir;
        this.currentYear = String.valueOf(Year.now().getValue());
    }

    public void generateSite() throws IOException {
        clearOutputDirectory();
        Files.createDirectories(Paths.get(outputDir));

        List<PostData> posts = loadPosts();

        generateHomePage();
        generatePostsPage(posts);
        generateBlogPosts(posts);
        generateRssFeed(posts);
        copyStaticAssets();

        System.out.println("Site generated successfully in: " + outputDir);
    }

    private List<PostData> loadPosts() throws IOException {
        URL postsUrl = getClass().getResource("/content/posts");
        if (postsUrl == null) {
            return List.of();
        }

        try {
            File postsDir = new File(postsUrl.toURI());
            File[] postFiles = postsDir.listFiles((dir, name) -> name.endsWith(".md"));
            if (postFiles == null || postFiles.length == 0) {
                return List.of();
            }

            List<PostData> posts = new ArrayList<>();
            for (File postFile : postFiles) {
                String markdown = Files.readString(postFile.toPath(), StandardCharsets.UTF_8);
                Map<String, String> metadata = MarkdownMetadataExtractor.extractMetadata(markdown);
                String body = MarkdownMetadataExtractor.stripMetadata(markdown);

                String slug = postFile.getName().replaceAll("\\.md$", "");
                String title = metadata.getOrDefault("title", slug.replace("-", " ").replace("_", " "));
                String date = metadata.getOrDefault("date", "Unknown date");
                String description = metadata.getOrDefault("description", "");

                posts.add(new PostData(slug, title, date, description, body));
            }

            posts.sort(Comparator.comparing(PostData::date).reversed());
            return posts;
        } catch (URISyntaxException e) {
            throw new IOException("Invalid URI for /content/posts", e);
        }
    }

    private void generateHomePage() throws IOException {
        Map<String, String> replacements = baseReplacements();
        replacements.put("title", SITE_AUTHOR + " | Home");
        replacements.put("description", escapeAttribute(DEFAULT_DESCRIPTION));
        replacements.put("ogType", "website");
        replacements.put("activeHome", "active");
        replacements.put("activePosts", "");
        replacements.put("content", readContentFile("about.html"));

        String html = processTemplate("base.html", replacements);
        writeFile(outputDir + "/index.html", html);
        writeFile(outputDir + "/about.html", html);
        System.out.println("Generated: index.html, about.html");
    }

    private void generatePostsPage(List<PostData> posts) throws IOException {
        Map<String, String> replacements = baseReplacements();
        replacements.put("title", "Posts | " + SITE_AUTHOR);
        replacements.put("description", escapeAttribute("Blog posts and technical write-ups by " + SITE_AUTHOR + "."));
        replacements.put("ogType", "website");
        replacements.put("activeHome", "");
        replacements.put("activePosts", "active");
        replacements.put("content", readContentFile("posts.html"));
        replacements.put("blog_list", generateBlogList(posts));

        String html = processTemplate("base.html", replacements);
        writeFile(outputDir + "/posts.html", html);
        System.out.println("Generated: posts.html");
    }

    private void generateBlogPosts(List<PostData> posts) throws IOException {
        Files.createDirectories(Paths.get(outputDir, "posts"));

        for (PostData post : posts) {
            MarkdownParser blockParser = MarkdownParser.fromString(post.markdownBody());
            blockParser.generateParseTree();
            HTMLRenderer htmlRenderer = new HTMLRenderer(blockParser.getBlockTrees());

            String htmlBody = injectPostMeta(htmlRenderer.renderHtml(), post);

            Map<String, String> replacements = baseReplacements();
            replacements.put("title", escapeHtml(post.title()) + " | " + SITE_AUTHOR);
            replacements.put("description", escapeAttribute(
                    post.description().isBlank() ? DEFAULT_DESCRIPTION : post.description()));
            replacements.put("ogType", "article");
            replacements.put("activeHome", "");
            replacements.put("activePosts", "active");
            replacements.put("content", htmlBody);
            replacements.put("blog_list", "");

            String renderedHtml = processTemplate("base.html", replacements);
            writeFile(outputDir + "/posts/" + post.slug() + "/index.html", renderedHtml);
            System.out.println("Generated: posts/" + post.slug());

            processImages(post.slug());
        }
    }

    private String injectPostMeta(String htmlBody, PostData post) {
        String meta = "<p class=\"post-meta\">"
                + escapeHtml(post.date())
                + " &middot; <a href=\"/posts\">&larr; All posts</a>"
                + "</p>";
        int h1End = htmlBody.indexOf("</h1>");
        if (h1End != -1) {
            int insertAt = h1End + "</h1>".length();
            return htmlBody.substring(0, insertAt) + meta + htmlBody.substring(insertAt);
        }
        return meta + htmlBody;
    }

    private void processImages(String slug) throws IOException {
        URL postsUrl = getClass().getResource("/content/posts/images");
        if (postsUrl == null) {
            throw new FileNotFoundException("Resource folder /content/posts/images not found.");
        }
        try {
            Path sourcePath = Paths.get(postsUrl.toURI()).resolve(slug);
            if (!Files.exists(sourcePath)) {
                return;
            }
            Path targetPath = Paths.get(outputDir, "posts", slug);
            copyDirectoryContents(sourcePath, targetPath);
        } catch (URISyntaxException e) {
            throw new IOException("Invalid URI for /content/posts/images", e);
        }
    }

    private String generateBlogList(List<PostData> posts) {
        if (posts.isEmpty()) {
            return "<section><p>No blog posts found.</p></section>";
        }

        StringBuilder blogList = new StringBuilder();
        blogList.append("<section>\n");

        for (PostData post : posts) {
            blogList.append("  <article class=\"blog-preview\">\n");
            blogList.append("    <h3><a href=\"/posts/")
                    .append(escapeAttribute(post.slug()))
                    .append("\">")
                    .append(escapeHtml(post.title()))
                    .append("</a></h3>\n");
            blogList.append("    <p class=\"meta\"><small>")
                    .append(escapeHtml(post.date()))
                    .append("</small></p>\n");
            if (!post.description().isBlank()) {
                blogList.append("    <p class=\"description\">")
                        .append(escapeHtml(post.description()))
                        .append("</p>\n");
            }
            blogList.append("  </article>\n");
        }

        blogList.append("</section>");
        return blogList.toString();
    }

    private void generateRssFeed(List<PostData> posts) throws IOException {
        StringBuilder rss = new StringBuilder();
        rss.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        rss.append("<rss version=\"2.0\">\n<channel>\n");
        rss.append("  <title>").append(escapeXml(SITE_AUTHOR)).append("</title>\n");
        rss.append("  <link>").append(SITE_URL).append("</link>\n");
        rss.append("  <description>").append(escapeXml(DEFAULT_DESCRIPTION)).append("</description>\n");

        for (PostData post : posts) {
            String link = SITE_URL + "/posts/" + post.slug();
            rss.append("  <item>\n");
            rss.append("    <title>").append(escapeXml(post.title())).append("</title>\n");
            rss.append("    <link>").append(escapeXml(link)).append("</link>\n");
            rss.append("    <guid>").append(escapeXml(link)).append("</guid>\n");
            String desc = post.description().isBlank() ? post.title() : post.description();
            rss.append("    <description>").append(escapeXml(desc)).append("</description>\n");
            try {
                LocalDate parsedDate = LocalDate.parse(post.date());
                String pubDate = parsedDate.atStartOfDay(ZoneOffset.UTC)
                        .format(DateTimeFormatter.RFC_1123_DATE_TIME);
                rss.append("    <pubDate>").append(pubDate).append("</pubDate>\n");
            } catch (Exception ignored) {
                // Skip invalid/non-ISO pubDate
            }
            rss.append("  </item>\n");
        }

        rss.append("</channel>\n</rss>\n");
        writeFile(outputDir + "/feed.xml", rss.toString());
        System.out.println("Generated: feed.xml");
    }

    private Map<String, String> baseReplacements() {
        Map<String, String> map = new HashMap<>();
        map.put("year", currentYear);
        return map;
    }

    private String processTemplate(String templateName, Map<String, String> replacements) throws IOException {
        String templateContent = readResourceFile("/templates/" + templateName);
        return TemplateEngine.fromString(templateContent).render(replacements);
    }

    private String readContentFile(String fileName) throws IOException {
        return readResourceFile("/content/" + fileName);
    }

    private String readResourceFile(String resourcePath) throws IOException {
        try (InputStream inputStream = getClass().getResourceAsStream(resourcePath)) {
            if (inputStream == null) {
                throw new IOException("Resource not found: " + resourcePath);
            }
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void copyStaticAssets() throws IOException {
        URL staticResourceUrl = getClass().getResource("/static");
        if (staticResourceUrl == null) {
            throw new FileNotFoundException("Static resource directory not found: /static");
        }
        try {
            Path staticSourcePath = Paths.get(staticResourceUrl.toURI());
            Path staticTargetPath = Paths.get(outputDir, "static");
            copyDirectoryContents(staticSourcePath, staticTargetPath);
            System.out.println("Copied all static assets from /static to " + staticTargetPath);
        } catch (URISyntaxException e) {
            throw new IOException("Invalid URI for /static", e);
        }
    }

    private void copyDirectoryContents(Path source, Path target) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path sourcePath : stream.toList()) {
                Path relativePath = source.relativize(sourcePath);
                Path targetPath = target.resolve(relativePath);

                if (Files.isDirectory(sourcePath)) {
                    Files.createDirectories(targetPath);
                } else {
                    Files.createDirectories(targetPath.getParent());
                    Files.copy(sourcePath, targetPath, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private void clearOutputDirectory() throws IOException {
        Path outputPath = Paths.get(outputDir);
        if (Files.exists(outputPath)) {
            System.out.println("Clearing existing output directory: " + outputDir);
            try (Stream<Path> stream = Files.walk(outputPath)) {
                for (Path path : stream.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private void writeFile(String filePath, String content) throws IOException {
        Path path = Paths.get(filePath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private String escapeHtml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private String escapeAttribute(String value) {
        return escapeHtml(value).replace("\"", "&quot;");
    }

    private String escapeXml(String value) {
        return escapeAttribute(value).replace("'", "&apos;");
    }
}
