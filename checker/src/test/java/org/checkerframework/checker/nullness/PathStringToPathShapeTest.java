package org.checkerframework.checker.nullness;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests {@link PathStringToPathShape}. Each test compares a result to an expected path shape, and
 * also checks that the result is no more specific than the path shape that the running JDK
 * computes.
 */
public class PathStringToPathShapeTest {

  /** Abbreviation for {@link PathShape#HAS_NAME}. */
  private static final PathShape HAS_NAME = PathShape.HAS_NAME;

  /** Abbreviation for {@link PathShape#HAS_PARENT}. */
  private static final PathShape HAS_PARENT = PathShape.HAS_PARENT;

  /** Abbreviation for {@link PathShape#UNKNOWN}. */
  private static final PathShape UNKNOWN = PathShape.UNKNOWN;

  /**
   * Checks the results of {@link PathStringToPathShape#forPath(String)} and {@link
   * PathStringToPathShape#forFile} on the given string.
   *
   * @param expected the expected path shape of both {@code Path.of(s)} and {@code new File(s)}
   * @param s a path string
   */
  private static void check(PathShape expected, String s) {
    Assert.assertEquals("forPath " + s, expected, PathStringToPathShape.forPath(s));
    Assert.assertEquals("forFile " + s, expected, PathStringToPathShape.forFile(s));
    checkSound("Path.of " + s, expected, actualPathShape(s));
    checkSound("new File " + s, expected, actualFileShape(s));
  }

  /**
   * Checks the result of {@link PathStringToPathShape#forPath(List)} on the given strings.
   *
   * @param expected the expected path shape of {@code Path.of(first, more...)}
   * @param first a path string, the first argument to {@code Path.of}
   * @param more path strings, the remaining arguments to {@code Path.of}
   */
  private static void checkJoin(PathShape expected, String first, String... more) {
    List<String> strings = new ArrayList<>();
    strings.add(first);
    strings.addAll(Arrays.asList(more));
    Assert.assertEquals("forPath " + strings, expected, PathStringToPathShape.forPath(strings));
    checkSound("Path.of " + strings, expected, actualPathShape(first, more));
  }

  /**
   * Fails if {@code expected} is more specific than {@code actual}.
   *
   * @param description a description of the path; used for diagnostics
   * @param expected the expected path shape of a path
   * @param actual the path shape that the running JDK computes for the path
   */
  private static void checkSound(String description, PathShape expected, PathShape actual) {
    Assert.assertTrue(
        description + ": expected " + expected + " is more specific than actual " + actual,
        expected.compareTo(actual) <= 0);
  }

  /**
   * Returns the path shape of {@code Path.of(first, more...)} on the current platform.
   *
   * @param first a path string, the first argument to {@code Path.of}
   * @param more path strings, the remaining arguments to {@code Path.of}
   * @return the path shape of {@code Path.of(first, more...)}, or {@code BOTTOM} if {@code Path.of}
   *     throws {@code InvalidPathException}
   */
  private static PathShape actualPathShape(String first, String... more) {
    Path p;
    try {
      p = Path.of(first, more);
    } catch (InvalidPathException e) {
      return PathShape.BOTTOM;
    }
    Path fileName = p.getFileName();
    return PathShape.of(fileName != null && !fileName.toString().isEmpty(), p.getParent() != null);
  }

  /**
   * Returns the path shape of {@code new File(s)} on the current platform.
   *
   * @param s a path string
   * @return the path shape of {@code new File(s)}
   */
  private static PathShape actualFileShape(String s) {
    File f = new File(s);
    return PathShape.of(!f.getName().isEmpty(), f.getParent() != null);
  }

  @Test
  public void testRelative() {
    check(HAS_NAME, "a");
    check(HAS_NAME, "a/");
    check(HAS_NAME, "a//");
    check(HAS_NAME, ".");
    check(HAS_NAME, "..");
    check(HAS_PARENT, "a/b");
    check(HAS_PARENT, "a//b/");
    check(HAS_PARENT, "a/..");
  }

  @Test
  public void testEmptyAndAbsolute() {
    check(UNKNOWN, "");
    check(UNKNOWN, "/");
    check(HAS_PARENT, "/a");
    check(HAS_PARENT, "/a/");
  }

  @Test
  public void testPlatformDependent() {
    // On Windows, a backslash is a separator.
    check(UNKNOWN, "\\");
    check(UNKNOWN, "\\a");
    check(UNKNOWN, "a\\b");
    // On Windows, "C:" and "C:\" are roots.
    check(UNKNOWN, "C:");
    check(UNKNOWN, "C:/");
    check(UNKNOWN, "C:\\");
    check(UNKNOWN, "C:\\foo");
    check(UNKNOWN, "/C:/");
    // On Windows, "//server/share" is a root as a Path, but it has a parent as a File.
    check(UNKNOWN, "//");
    check(UNKNOWN, "//server/share");
    check(UNKNOWN, "\\\\server\\share");
    // On Windows, "\\?\" is the long-path prefix.
    check(UNKNOWN, "\\\\?\\C:\\");
  }

  @Test
  public void testInvalid() {
    // On Windows, `Path.of` throws an exception for each of these strings.
    check(HAS_NAME, "a?b");
    check(HAS_NAME, "a ");
    // On every platform, `Path.of` throws an exception for a string that contains NUL.
    check(HAS_NAME, "a\u0000b");
  }

  @Test
  public void testJoin() {
    checkJoin(HAS_NAME, "a");
    checkJoin(HAS_PARENT, "a", "b");
    checkJoin(HAS_PARENT, "a", "", "b");
    checkJoin(HAS_NAME, "", "a");
    checkJoin(HAS_NAME, "a", "");
    checkJoin(UNKNOWN, "", "");
    checkJoin(UNKNOWN, "/", "");
    checkJoin(HAS_PARENT, "a/", "/b");
    // The result of joining these strings starts with two slashes, which on Windows starts a UNC
    // path.
    checkJoin(UNKNOWN, "/", "a");
    checkJoin(UNKNOWN, "/", "server", "share");
    // On Windows, joining these strings forms the long-path prefix, so the path is the root "C:\".
    checkJoin(UNKNOWN, "\\\\?", "C:\\");
  }

  @Test(expected = IllegalArgumentException.class)
  public void testJoinEmpty() {
    PathStringToPathShape.forPath(new ArrayList<>());
  }
}
