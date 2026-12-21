package org.checkerframework.framework.stub;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.checkerframework.framework.stub.AnnotationFileUtil.AnnotationFileType;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Tests for {@link AnnotationFileUtil}. */
public class AnnotationFileUtilTest {

  /** A temporary directory, deleted after each test. */
  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  /**
   * Returns the descriptions of the annotation files found at the given location, in order.
   *
   * @param location a file, directory, or archive
   * @param fileType the file type to collect
   * @return the descriptions of the files that {@link AnnotationFileUtil#forEachAnnotationFile}
   *     found
   */
  private static List<String> descriptions(File location, AnnotationFileType fileType) {
    List<AnnotationFileResource> resources =
        AnnotationFileTestUtil.annotationFiles(location, fileType);
    List<String> result = new ArrayList<>(resources.size());
    for (AnnotationFileResource resource : resources) {
      result.add(resource.getDescription());
    }
    return result;
  }

  /** Tests that a zip archive contributes the files in it whose names match the file type. */
  @Test
  public void stubFilesInZipArchive() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "stubs.zip"),
            "java/lang/String.astub",
            "README.txt",
            "Other.ajava");

    Assert.assertEquals(
        Arrays.asList(zip.getPath() + "!java/lang/String.astub"),
        descriptions(zip, AnnotationFileType.COMMAND_LINE_STUB));
    Assert.assertEquals(
        Arrays.asList(zip.getPath() + "!Other.ajava"), descriptions(zip, AnnotationFileType.AJAVA));
  }

  /** Tests that the contents of an entry in a zip archive can be read. */
  @Test
  public void readEntryInZipArchive() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "stubs.zip"), "java/lang/String.astub");

    List<AnnotationFileResource> resources =
        AnnotationFileTestUtil.annotationFiles(zip, AnnotationFileType.COMMAND_LINE_STUB);
    Assert.assertEquals(1, resources.size());
    try (InputStream in = resources.get(0).getInputStream()) {
      Assert.assertEquals(
          "package java.lang;", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  /**
   * Tests that a file named explicitly is used even if its name does not end with {@code .astub}.
   */
  @Test
  public void explicitFileIsUsedRegardlessOfName() throws IOException {
    File stub =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), "my-stubs.txt"), "package java.lang;");

    Assert.assertEquals(
        Arrays.asList(stub.getAbsolutePath()),
        descriptions(stub, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that a named archive that cannot be opened yields a resource whose contents cannot be
   * read, rather than being treated as empty.
   */
  @Test
  public void corruptArchive() throws IOException {
    File jar = AnnotationFileTestUtil.write(new File(tmp.getRoot(), "stubs.jar"), "not a jar file");

    List<AnnotationFileResource> resources =
        AnnotationFileTestUtil.annotationFiles(jar, AnnotationFileType.COMMAND_LINE_STUB);
    Assert.assertEquals(1, resources.size());
    Assert.assertEquals(jar.getPath(), resources.get(0).getDescription());
    Assert.assertThrows(IOException.class, () -> resources.get(0).getInputStream());
  }

  /** Tests that a directory contributes only the files in it whose names match the file type. */
  @Test
  public void directoryUsesOnlyFilesWithMatchingName() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    AnnotationFileTestUtil.write(new File(dir, "notes.txt"), "not a stub file");
    File b = AnnotationFileTestUtil.write(new File(dir, "sub/B.astub"), "package p;");
    AnnotationFileTestUtil.write(new File(dir, "sub/C.ajava"), "package p;");

    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath(), b.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Returns a new symbolic link {@code link} whose target is {@code target}. Skips the calling test
   * if the file system does not support symbolic links or if the user lacks the privilege to create
   * one.
   *
   * @param link the symbolic link to create
   * @param target a file or directory
   * @return {@code link}
   * @throws IOException if creating the link fails for another reason, such as that {@code link}
   *     already exists
   */
  private static File symbolicLink(File link, File target) throws IOException {
    try {
      Files.createSymbolicLink(link.toPath(), target.toPath());
    } catch (UnsupportedOperationException e) {
      Assume.assumeNoException(e);
    } catch (FileSystemException e) {
      // On Windows, a user who lacks the privilege to create a symbolic link gets a
      // FileSystemException, not an instance of a subclass such as AccessDeniedException.
      if (e.getClass() != FileSystemException.class) {
        throw e;
      }
      Assume.assumeNoException(e);
    }
    return link;
  }

  /**
   * Tests that a symbolic link to an enclosing directory does not make the search recurse forever.
   */
  @Test
  public void symbolicLinkLoopIsSearchedOnce() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    symbolicLink(new File(dir, "loop"), dir);

    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that {@link AnnotationFileUtil#forEachAnnotationFile} searches a directory only once when
   * two symbolic links lead to it.
   */
  @Test
  public void directoryReachedTwiceIsSearchedOnce() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File shared = tmp.newFolder("shared");
    AnnotationFileTestUtil.write(new File(shared, "A.astub"), "package p;");
    symbolicLink(new File(dir, "link1"), shared);
    symbolicLink(new File(dir, "link2"), shared);

    Assert.assertEquals(
        Arrays.asList(new File(dir, "link1/A.astub").getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that {@link AnnotationFileUtil#forEachAnnotationFile} does not follow a symbolic link to
   * a directory that contains the named directory.
   */
  @Test
  public void symbolicLinkToAncestorIsNotFollowed() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    AnnotationFileTestUtil.write(new File(tmp.getRoot(), "other/B.astub"), "package p;");
    symbolicLink(new File(dir, "up"), new File(".."));

    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that {@link AnnotationFileUtil#forEachAnnotationFile} passes an annotation file to its
   * action only once when a symbolic link in the same directory gives the file a second name.
   */
  @Test
  public void fileReachedTwiceIsReadOnce() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    symbolicLink(new File(dir, "B.astub"), a);

    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that an archive whose file name extension is upper case is read as an archive. */
  @Test
  public void upperCaseArchiveExtension() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "STUBS.ZIP"), "java/lang/String.astub");
    Assert.assertEquals(
        Arrays.asList(zip.getPath() + "!java/lang/String.astub"),
        descriptions(zip, AnnotationFileType.COMMAND_LINE_STUB));

    File jar =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "STUBS.JAR"), "java/lang/String.astub");
    Assert.assertEquals(
        Arrays.asList(jar.getPath() + "!java/lang/String.astub"),
        descriptions(jar, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that an archive found by searching a directory is not opened. */
  @Test
  public void archiveInDirectoryIsNotOpened() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    AnnotationFileTestUtil.writeStubJar(new File(dir, "backup.zip"), "A.astub");
    AnnotationFileTestUtil.writeStubJar(new File(dir, "sub/lib.jar"), "B.astub");

    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that hidden files, such as macOS metadata files, are not used. */
  @Test
  public void hiddenFilesAreNotUsed() throws IOException {
    File jar =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "stubs.jar"),
            "java/lang/String.astub",
            "__MACOSX/java/lang/._String.astub");
    Assert.assertEquals(
        Arrays.asList(jar.getPath() + "!java/lang/String.astub"),
        descriptions(jar, AnnotationFileType.COMMAND_LINE_STUB));

    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    AnnotationFileTestUtil.write(new File(dir, "._A.astub"), "not a stub file");
    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that an ajava file named explicitly is used only if its name ends with ".ajava". */
  @Test
  public void explicitAjavaFileMustNotBeRenamed() throws IOException {
    File ajava =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), "Foo-checker.ajava"), "package p;");
    File renamed =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), "Foo-annotations.txt"), "package p;");

    Assert.assertEquals(
        Arrays.asList(ajava.getAbsolutePath()), descriptions(ajava, AnnotationFileType.AJAVA));
    Assert.assertEquals(Arrays.asList(), descriptions(renamed, AnnotationFileType.AJAVA));
  }

  /** Tests that an ajava file named explicitly as a stub file is not used. */
  @Test
  public void explicitAjavaFileIsNotAStubFile() throws IOException {
    File ajava =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), "Foo-checker.ajava"), "package p;");

    Assert.assertEquals(Arrays.asList(), descriptions(ajava, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that the files in a hidden directory, or under a hidden archive entry, are not used. */
  @Test
  public void hiddenDirectoriesAreNotSearched() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    AnnotationFileTestUtil.write(new File(dir, ".history/A_20231010.astub"), "package p;");
    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));

    File jar =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "stubs.jar"),
            "java/lang/String.astub",
            ".backup/java/lang/String.astub");
    Assert.assertEquals(
        Arrays.asList(jar.getPath() + "!java/lang/String.astub"),
        descriptions(jar, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that a "." or ".." component of an archive entry's name does not make it hidden. */
  @Test
  public void currentDirectoryComponentIsNotHidden() throws IOException {
    File jar =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "stubs.jar"),
            "./java/lang/String.astub",
            "java/./lang/../lang/Integer.astub",
            "./java/.hidden/Long.astub");
    Assert.assertEquals(
        Arrays.asList(
            jar.getPath() + "!./java/lang/String.astub",
            jar.getPath() + "!java/./lang/../lang/Integer.astub"),
        descriptions(jar, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /** Tests that a hidden directory that is named explicitly is searched. */
  @Test
  public void explicitHiddenDirectoryIsSearched() throws IOException {
    File dir = tmp.newFolder(".stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    Assert.assertEquals(
        Arrays.asList(a.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that each archive within a directory that contains an annotation file of the requested
   * type is passed to the skipped action, and that no other archive is.
   */
  @Test
  public void archiveInDirectoryIsReported() throws IOException {
    File dir = tmp.newFolder("stubdir");
    AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    File backup = AnnotationFileTestUtil.writeStubJar(new File(dir, "backup.zip"), "A.astub");
    AnnotationFileTestUtil.writeStubJar(
        new File(dir, "classes.jar"), "p/A.class", "p/B.ajava", "__MACOSX/._A.astub");
    File lib = AnnotationFileTestUtil.writeStubJar(new File(dir, "sub/lib.jar"), "B.astub");

    List<File> skipped = new ArrayList<>();
    AnnotationFileUtil.forEachAnnotationFile(
        dir, AnnotationFileType.COMMAND_LINE_STUB, resource -> {}, skipped::add);
    Assert.assertEquals(Arrays.asList(backup, lib), skipped);
  }

  /**
   * Tests that a directory that cannot be listed, within a named directory, yields a resource whose
   * contents cannot be read, as a named directory that cannot be listed does.
   */
  @Test
  public void unlistableDirectoryInDirectory() throws IOException {
    File dir = tmp.newFolder("stubdir");
    File a = AnnotationFileTestUtil.write(new File(dir, "A.astub"), "package p;");
    File sub = new File(dir, "sub");
    AnnotationFileTestUtil.write(new File(sub, "B.astub"), "package p;");
    // Making a directory unreadable has no effect for the root user.
    Assume.assumeTrue(sub.setReadable(false));
    try {
      Assume.assumeTrue(sub.listFiles() == null);
      List<AnnotationFileResource> used = new ArrayList<>();
      List<File> skipped = new ArrayList<>();
      AnnotationFileUtil.forEachAnnotationFile(
          dir, AnnotationFileType.COMMAND_LINE_STUB, used::add, skipped::add);
      Assert.assertEquals(2, used.size());
      Assert.assertEquals(a.getAbsolutePath(), used.get(0).getDescription());
      Assert.assertEquals(sub.getPath(), used.get(1).getDescription());
      Assert.assertThrows(IOException.class, () -> used.get(1).getInputStream());
      Assert.assertEquals(Arrays.asList(), skipped);
    } finally {
      sub.setReadable(true);
    }
  }

  /** Tests that a hidden file named explicitly is used if its name indicates its file type. */
  @Test
  public void explicitHiddenFileIsUsed() throws IOException {
    File ajava =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), ".Foo-checker.ajava"), "package p;");
    File stub = AnnotationFileTestUtil.write(new File(tmp.getRoot(), ".Foo.astub"), "package p;");

    Assert.assertEquals(
        Arrays.asList(ajava.getAbsolutePath()), descriptions(ajava, AnnotationFileType.AJAVA));
    Assert.assertEquals(Arrays.asList(), descriptions(ajava, AnnotationFileType.COMMAND_LINE_STUB));
    Assert.assertEquals(
        Arrays.asList(stub.getAbsolutePath()),
        descriptions(stub, AnnotationFileType.COMMAND_LINE_STUB));
  }

  /**
   * Tests that an IntelliJ IDEA annotation file named explicitly is used, whatever its name, and
   * that a directory or archive contributes only the files in it named {@code annotations.xml}.
   */
  @Test
  public void intellijAnnotationsFiles() throws IOException {
    File dir = tmp.newFolder("intellijdir");
    File xml = AnnotationFileTestUtil.write(new File(dir, "java/lang/annotations.xml"), "<root/>");
    File other = AnnotationFileTestUtil.write(new File(dir, "java/lang/other.xml"), "<root/>");

    Assert.assertEquals(
        Arrays.asList(xml.getAbsolutePath()),
        descriptions(xml, AnnotationFileType.INTELLIJ_ANNOTATIONS));
    Assert.assertEquals(
        Arrays.asList(other.getAbsolutePath()),
        descriptions(other, AnnotationFileType.INTELLIJ_ANNOTATIONS));
    Assert.assertEquals(
        Arrays.asList(xml.getAbsolutePath()),
        descriptions(dir, AnnotationFileType.INTELLIJ_ANNOTATIONS));

    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "annotations.zip"),
            "java/lang/annotations.xml",
            "java/lang/other.xml",
            "java/util/annotations.xml",
            "pom.xml");
    Assert.assertEquals(
        Arrays.asList(
            zip.getPath() + "!java/lang/annotations.xml",
            zip.getPath() + "!java/util/annotations.xml"),
        descriptions(zip, AnnotationFileType.INTELLIJ_ANNOTATIONS));
  }

  /** Tests that a directory entry in an archive is not an annotation file, whatever its name. */
  @Test
  public void directoryEntryInArchiveIsNotUsed() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "annotations.zip"), "p/annotations.xml/");
    Assert.assertEquals(
        Arrays.asList(), descriptions(zip, AnnotationFileType.INTELLIJ_ANNOTATIONS));
  }

  /**
   * Tests that the entries in a zip archive are looked up by the end of their names, and that a
   * hidden entry is omitted.
   */
  @Test
  public void archiveEntriesInZipArchive() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "ajava.zip"),
            "p/Foo-checker.ajava",
            "Bar-checker.ajava",
            "p/Foo-otherchecker.ajava",
            "__MACOSX/p/._Foo-checker.ajava");

    Map<String, List<AnnotationFileResource>> entries =
        AnnotationFileUtil.archiveEntries(zip, "-checker.ajava");
    Assert.assertEquals(
        new HashSet<>(Arrays.asList("p/Foo-checker.ajava", "Bar-checker.ajava")), entries.keySet());
    List<AnnotationFileResource> fooEntries = entries.get("p/Foo-checker.ajava");
    Assert.assertNotNull(fooEntries);
    Assert.assertEquals(1, fooEntries.size());
    AnnotationFileResource entry = fooEntries.get(0);
    Assert.assertEquals(zip.getPath() + "!p/Foo-checker.ajava", entry.getDescription());
    try (InputStream in = entry.getInputStream()) {
      Assert.assertEquals(
          "package java.lang;", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  /**
   * Tests that archive entries are keyed by their normalized names, that each resource retains its
   * entry's original name, that entries with the same normalized name are all returned, and that an
   * entry outside the archive's root is omitted.
   */
  @Test
  public void archiveEntriesAreKeyedByNormalizedName() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "ajava.zip"),
            "./p/Foo-checker.ajava",
            "q/./r/../Bar-checker.ajava",
            "q/Bar-checker.ajava",
            "../Baz-checker.ajava");

    Map<String, List<AnnotationFileResource>> entries =
        AnnotationFileUtil.archiveEntries(zip, "-checker.ajava");
    Assert.assertEquals(
        new HashSet<>(Arrays.asList("p/Foo-checker.ajava", "q/Bar-checker.ajava")),
        entries.keySet());

    List<AnnotationFileResource> fooEntries = entries.get("p/Foo-checker.ajava");
    Assert.assertEquals(1, fooEntries.size());
    Assert.assertEquals(
        zip.getPath() + "!./p/Foo-checker.ajava", fooEntries.get(0).getDescription());
    try (InputStream in = fooEntries.get(0).getInputStream()) {
      Assert.assertEquals(
          "package java.lang;", new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }

    List<String> barDescriptions = new ArrayList<>();
    for (AnnotationFileResource resource : entries.get("q/Bar-checker.ajava")) {
      barDescriptions.add(resource.getDescription());
    }
    Assert.assertEquals(
        Arrays.asList(
            zip.getPath() + "!q/./r/../Bar-checker.ajava", zip.getPath() + "!q/Bar-checker.ajava"),
        barDescriptions);
  }

  /** Tests the normalization of archive entry names. */
  @Test
  public void normalizeEntryName() {
    Assert.assertEquals("p/Foo.ajava", AnnotationFileUtil.normalizeEntryName("p/Foo.ajava"));
    Assert.assertEquals("p/Foo.ajava", AnnotationFileUtil.normalizeEntryName("./p/Foo.ajava"));
    Assert.assertEquals("p/Foo.ajava", AnnotationFileUtil.normalizeEntryName("/p//Foo.ajava"));
    Assert.assertEquals("p/Foo.ajava", AnnotationFileUtil.normalizeEntryName("p/q/../Foo.ajava"));
    Assert.assertNull(AnnotationFileUtil.normalizeEntryName("../Foo.ajava"));
    Assert.assertNull(AnnotationFileUtil.normalizeEntryName("p/../../Foo.ajava"));
  }

  /** Tests that an archive that cannot be opened yields an exception. */
  @Test
  public void archiveEntriesInUnreadableArchive() throws IOException {
    File notZip =
        AnnotationFileTestUtil.write(new File(tmp.getRoot(), "not-an-archive.zip"), "package p;");

    Assert.assertThrows(
        IOException.class, () -> AnnotationFileUtil.archiveEntries(notZip, "-checker.ajava"));
  }

  /**
   * Tests that a relative location that exists only under the {@code test.src} directory, such as
   * an ajava archive in a jtreg test, is found in that directory.
   */
  @Test
  public void findFileSystemLocationInTestSrc() throws IOException {
    File zip =
        AnnotationFileTestUtil.writeStubJar(
            new File(tmp.getRoot(), "ajava-for-test-src.zip"), "p/Foo-checker.ajava");
    File absent = new File(tmp.getRoot(), "absent.zip");
    String oldTestSrc = System.getProperty("test.src");
    try {
      System.clearProperty("test.src");
      Assert.assertNull(AnnotationFileUtil.findFileSystemLocation(zip.getName()));

      System.setProperty("test.src", tmp.getRoot().getPath());
      File found = AnnotationFileUtil.findFileSystemLocation(zip.getName());
      Assert.assertEquals(zip, found);
      Assert.assertNotNull(
          AnnotationFileUtil.archiveEntries(found, "-checker.ajava").get("p/Foo-checker.ajava"));
      // An absolute path is not looked for relative to test.src.
      Assert.assertNull(AnnotationFileUtil.findFileSystemLocation(absent.getAbsolutePath()));
    } finally {
      if (oldTestSrc == null) {
        System.clearProperty("test.src");
      } else {
        System.setProperty("test.src", oldTestSrc);
      }
    }
  }

  /** Tests that a nonexistent location yields null. */
  @Test
  public void nonexistentLocation() {
    Assert.assertNull(
        AnnotationFileUtil.findFileSystemLocation(
            new File(tmp.getRoot(), "does-not-exist.astub").getPath()));
  }

  /**
   * Tests that a named directory that cannot be listed yields a resource whose contents cannot be
   * read, rather than being treated as empty.
   */
  @Test
  public void unlistableDirectory() throws IOException {
    File dir = tmp.newFolder("stubs");
    AnnotationFileTestUtil.write(new File(dir, "A.astub"), "class A {}");
    // Making a directory unreadable has no effect for the root user.
    Assume.assumeTrue(dir.setReadable(false));
    try {
      Assume.assumeTrue(dir.listFiles() == null);
      List<AnnotationFileResource> resources =
          AnnotationFileTestUtil.annotationFiles(dir, AnnotationFileType.COMMAND_LINE_STUB);
      Assert.assertEquals(1, resources.size());
      Assert.assertEquals(dir.getPath(), resources.get(0).getDescription());
      Assert.assertThrows(IOException.class, () -> resources.get(0).getInputStream());
    } finally {
      dir.setReadable(true);
    }
  }
}
