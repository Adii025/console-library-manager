import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.ByteArrayOutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LibraryApp {
    /** One physical copy: owns field validation and its own status transitions. */
    static final class Book {
        private final int id;
        private final String title;
        private boolean borrowed;

        Book(int id, String title) {
            if (id <= 0) {
                throw new IllegalArgumentException("ID must be positive");
            }
            // Check the trimmed value: it is the value that gets stored.
            String trimmed = title == null ? "" : title.trim();
            if (trimmed.isBlank() || trimmed.length() > 120 || title.indexOf('\t') >= 0
                    || title.indexOf('\n') >= 0 || title.indexOf('\r') >= 0) {
                throw new IllegalArgumentException(
                        "Title must be 1-120 code units without tabs or line breaks");
            }
            this.id = id;
            this.title = trimmed;
        }

        int getId() { return id; }
        String getTitle() { return title; }
        boolean isBorrowed() { return borrowed; }
        String status() { return borrowed ? "BORROWED" : "AVAILABLE"; }
        String toRow() { return id + "\t" + title + "\t" + status(); }

        void borrow() {
            if (borrowed) {
                throw new IllegalStateException("Book is already borrowed");
            }
            borrowed = true;
        }

        void returnBook() {
            if (!borrowed) {
                throw new IllegalStateException("Book is already available");
            }
            borrowed = false;
        }
    }

    /** The collection: owns uniqueness, lookup, search and persistence. */
    static final class Library {
        private final Map<Integer, Book> books = new LinkedHashMap<>();

        void add(int id, String title) {
            Book book = new Book(id, title);
            if (books.containsKey(id)) {
                throw new IllegalArgumentException("Duplicate ID: " + id);
            }
            books.put(id, book);
        }

        Book requireBook(int id) {
            Book book = books.get(id);
            if (book == null) {
                throw new IllegalArgumentException("Unknown ID: " + id);
            }
            return book;
        }

        void borrow(int id) { requireBook(id).borrow(); }
        void returnBook(int id) { requireBook(id).returnBook(); }
        List<Book> all() { return List.copyOf(books.values()); }

        List<Book> search(String term) {
            if (term == null || term.isBlank()) {
                throw new IllegalArgumentException("Search term must not be blank");
            }
            String needle = term.trim().toLowerCase(Locale.ROOT);
            return books.values().stream()
                    .filter(b -> b.getTitle().toLowerCase(Locale.ROOT).contains(needle))
                    .toList();
        }

        void save(Path path) throws IOException {
            List<String> rows = new ArrayList<>();
            for (Book book : books.values()) {
                rows.add(book.toRow());
            }
            Files.write(path, rows, StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);
        }

        static Library load(Path path) throws IOException {
            Library candidate = new Library();
            // ISO-8859-1 maps each byte to one char, so lines can be split first and
            // each one decoded strictly, which gives bad UTF-8 a line number.
            List<String> rawRows = Files.readAllLines(path, StandardCharsets.ISO_8859_1);
            for (int index = 0; index < rawRows.size(); index++) {
                try {
                    byte[] bytes = rawRows.get(index).getBytes(StandardCharsets.ISO_8859_1);
                    String row = StandardCharsets.UTF_8.newDecoder()
                            .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                    String[] fields = row.split("\t", -1);
                    if (fields.length != 3) {
                        throw new IllegalArgumentException("Expected exactly 3 fields");
                    }
                    if (!"AVAILABLE".equals(fields[2]) && !"BORROWED".equals(fields[2])) {
                        throw new IllegalArgumentException("Unknown status");
                    }
                    int id = Integer.parseInt(fields[0]);
                    candidate.add(id, fields[1]);
                    if ("BORROWED".equals(fields[2])) {
                        candidate.borrow(id);
                    }
                } catch (CharacterCodingException e) {
                    throw new IOException("Invalid record at line " + (index + 1)
                            + ": not valid UTF-8", e);
                } catch (IllegalArgumentException e) {
                    throw new IOException("Invalid record at line " + (index + 1)
                            + ": " + e.getMessage(), e);
                }
            }
            return candidate;
        }
    }

    /** Console boundary: prompts, parses text, calls Library, reports results. */
    static final class ConsoleMenu {
        private final BufferedReader in;
        private final PrintStream out;
        private Library library = new Library();

        ConsoleMenu(BufferedReader in, PrintStream out) {
            this.in = in;
            this.out = out;
        }

        /** Signals end of input from any prompt. */
        private static final class EndOfInput extends RuntimeException {
            private static final long serialVersionUID = 1L;
        }

        private String prompt(String label) throws IOException {
            out.print(label);
            out.flush();
            String line = in.readLine();
            if (line == null) {
                throw new EndOfInput();
            }
            return line;
        }

        private int promptId() throws IOException {
            String text = prompt("ID: ").trim();
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("ID must be a whole number from 1 to "
                        + Integer.MAX_VALUE);
            }
        }

        private Path promptPath() throws IOException {
            String text = prompt("File path: ");
            if (text.isBlank()) {
                throw new IllegalArgumentException("File path must not be blank");
            }
            return Path.of(text);
        }

        private void print(List<Book> books, String emptyMessage) {
            if (books.isEmpty()) {
                out.println(emptyMessage);
            }
            for (Book b : books) {
                out.println(b.getId() + " | " + b.getTitle() + " | " + b.status());
            }
        }

        void run() throws IOException {
            try {
                while (true) {
                    out.println("\n1 Add  2 List  3 Search  4 Borrow  5 Return  6 Save  7 Load  8 Exit");
                    String choice = prompt("Choice: ").trim();
                    if (choice.equals("8")) {
                        out.println("Goodbye.");
                        return;
                    }
                    try {
                        handle(choice);
                    } catch (FileAlreadyExistsException e) {
                        out.println("Error: file already exists, not overwritten: " + e.getFile());
                    } catch (NoSuchFileException e) {
                        out.println("Error: file or folder not found: " + e.getFile());
                    } catch (IOException e) {
                        out.println("Error: file operation failed: " + e.getMessage());
                        if (choice.equals("6")) {
                            out.println("Any partial file is not a valid snapshot.");
                        }
                    } catch (IllegalArgumentException | IllegalStateException e) {
                        out.println("Error: " + e.getMessage());
                    }
                }
            } catch (EndOfInput e) {
                out.println("\nEnd of input. Goodbye.");
            }
        }

        private void handle(String choice) throws IOException {
            switch (choice) {
                case "1" -> {
                    int id = promptId();
                    library.add(id, prompt("Title: "));
                    out.println("Added.");
                }
                case "2" -> print(library.all(), "The library is empty.");
                case "3" -> print(library.search(prompt("Search term: ")), "No matches.");
                case "4" -> {
                    library.borrow(promptId());
                    out.println("Borrowed.");
                }
                case "5" -> {
                    library.returnBook(promptId());
                    out.println("Returned.");
                }
                case "6" -> {
                    library.save(promptPath());
                    out.println("Saved.");
                }
                case "7" -> {
                    library = Library.load(promptPath()); // assigned only if fully valid
                    out.println("Loaded.");
                }
                default -> out.println("Error: choose a number from 1 to 8.");
            }
        }
    }

    @FunctionalInterface
    interface CheckedAction { void run() throws Exception; }

    private static int checks = 0;

    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
        checks++;
        System.out.println("PASS " + checks + ": " + description);
    }

    private static void expect(Class<? extends Exception> type, String description,
            CheckedAction action) throws Exception {
        try {
            action.run();
        } catch (Exception e) {
            check(type.isInstance(e), description);
            return;
        }
        throw new AssertionError("No exception: " + description);
    }

    private static String session(String input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new ConsoleMenu(new BufferedReader(new StringReader(input)),
                new PrintStream(bytes, true, StandardCharsets.UTF_8)).run();
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static void selfTest() throws Exception {
        Library library = new Library();
        library.add(1, " Java Basics ");
        library.add(2, "Algorithms");
        check(library.all().size() == 2, "two books added");
        check(library.requireBook(1).getTitle().equals("Java Basics"), "title trimmed");
        expect(IllegalArgumentException.class, "duplicate ID rejected", () -> library.add(1, "X"));
        check(library.requireBook(1).getTitle().equals("Java Basics"), "duplicate preserves book");
        expect(IllegalArgumentException.class, "ID 0 rejected", () -> library.add(0, "X"));
        expect(IllegalArgumentException.class, "negative ID rejected", () -> library.add(-1, "X"));
        for (String bad : new String[] {null, " ", "\u0001", "\u2003", "a\tb", "a\nb", "a\rb",
                "x".repeat(121)}) {
            expect(IllegalArgumentException.class, "invalid title rejected",
                    () -> library.add(3, bad));
        }
        check(library.all().size() == 2, "rejected adds change nothing");
        Library edge = new Library();
        edge.add(Integer.MAX_VALUE, "x".repeat(120));
        edge.add(1, "x".repeat(120));
        check(edge.all().size() == 2, "max ID, 120-unit title, repeated title accepted");
        expect(IllegalArgumentException.class, "absent borrow rejected", () -> library.borrow(99));
        expect(IllegalArgumentException.class, "absent return rejected", () -> library.returnBook(99));
        library.borrow(1);
        check(library.requireBook(1).isBorrowed(), "borrow works");
        expect(IllegalStateException.class, "second borrow rejected", () -> library.borrow(1));
        check(library.requireBook(1).isBorrowed(), "state kept after rejected borrow");
        library.returnBook(1);
        check(!library.requireBook(1).isBorrowed(), "return works");
        expect(IllegalStateException.class, "second return rejected", () -> library.returnBook(1));
        check(library.search("  jAVa ").size() == 1, "search ignores case and outer spaces");
        check(library.search("zzz").isEmpty(), "search with no match");
        expect(IllegalArgumentException.class, "blank search rejected", () -> library.search(" "));
        library.borrow(2);

        Path dir = Files.createTempDirectory("library-course-");
        Path saved = dir.resolve("books.tsv");
        Path bad = dir.resolve("bad.tsv");
        try {
            library.save(saved);
            Library restored = Library.load(saved);
            check(restored.all().stream().map(Book::toRow).toList()
                    .equals(library.all().stream().map(Book::toRow).toList()),
                    "round trip keeps order, titles and status");
            expect(FileAlreadyExistsException.class, "existing target rejected",
                    () -> new Library().save(saved));
            check(Library.load(saved).all().size() == 2, "existing file unchanged");
            expect(IOException.class, "missing file rejected",
                    () -> Library.load(dir.resolve("none.tsv")));
            for (String row : new String[] {"8\tB\tUNKNOWN", "8\tB", "x\tB\tAVAILABLE",
                    "0\tB\tAVAILABLE", "8\t \tAVAILABLE", "7\tB\tAVAILABLE", ""}) {
                Files.writeString(bad, "7\tGood\tAVAILABLE\n" + row + "\n");
                try {
                    Library.load(bad);
                    throw new AssertionError("Accepted: " + row);
                } catch (IOException e) {
                    check(e.getMessage().contains("line 2"), "malformed row reports line 2");
                }
            }
            Files.write(bad, new byte[] {'1', '\t', (byte) 0xff, '\t', 'A'});
            expect(IOException.class, "invalid UTF-8 rejected", () -> Library.load(bad));

            String out = session("1\n5\nDune\n7\n" + bad + "\n2\n8\n");
            check(out.contains("line 1") && out.contains("5 | Dune | AVAILABLE"),
                    "menu keeps library after failed load");
            out = session("7\n" + saved + "\n3\nALGO\n8\n");
            check(out.contains("2 | Algorithms | BORROWED"), "menu load and search");
            out = session("1\nabc\n9\n3\n\n2\n8\n");
            check(out.contains("whole number") && out.contains("choose a number")
                    && out.contains("must not be blank") && out.contains("library is empty"),
                    "menu recovers from bad input");
            check(session("").contains("End of input"), "EOF at menu");
            check(session("1\n4\n").contains("End of input"), "EOF inside add");
        } finally {
            Files.deleteIfExists(saved);
            Files.deleteIfExists(bad);
            Files.deleteIfExists(dir);
        }
        System.out.println("All self-tests passed: " + checks);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--self-test".equals(args[0])) {
            selfTest();
            return;
        }
        new ConsoleMenu(new BufferedReader(
                new InputStreamReader(System.in, Charset.defaultCharset())), System.out).run();
    }
}
