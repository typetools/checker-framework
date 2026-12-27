package org.checkerframework.checker.nullness;

import java.io.File;
import java.util.List;
import java.util.StringJoiner;

/**
 * Converts path strings to {@link PathShape}s. Given a string, it returns a path shape of the
 * corresponding {@link java.nio.file.Path} or {@link java.io.File}. That conversion is this class's
 * only purpose; operations on path shapes are in {@link PathShape}.
 *
 * <p>Each result is correct under both Unix and Windows rules, because the compiled program might
 * run on a different platform than the compiler does. The JDK applies only the rules of the
 * platform that it is running on. Therefore, this class calls the JDK only for a string that every
 * platform parses the same way. For any other string, such as {@code C:\foo}, this class returns
 * {@link PathShape#UNKNOWN}, which is correct but might be imprecise.
 *
 * @checker_framework.manual #path-shape-checker Path Shape Checker
 */
public final class PathStringToPathShape {

  /** Do not instantiate. */
  private PathStringToPathShape() {
    throw new Error("Do not instantiate");
  }

  /**
   * Returns a path shape of {@code Path.of(s)}.
   *
   * @param s a path string
   * @return a path shape of {@code Path.of(s)}; it is {@code UNKNOWN} if platforms might parse
   *     {@code s} differently
   */
  public static PathShape forPath(String s) {
    // This does not call `Path.of(s)`, which throws an exception on Windows for some strings that
    // are valid on Unix, such as "a?b".  If `Path.of(s)` does not throw an exception and `s` is
    // parsed the same way on every platform, then `Path.of(s)` and `new File(s)` have the same
    // path shape.
    return forFile(s);
  }

  /**
   * Returns a path shape of {@code Path.of(first, more...)}.
   *
   * @param strings a non-empty list of the arguments to {@code Path.of}: {@code first}, followed by
   *     the elements of {@code more}
   * @return a path shape of {@code Path.of(first, more...)}; it is {@code UNKNOWN} if platforms
   *     might parse the arguments differently
   * @throws IllegalArgumentException if {@code strings} is empty
   */
  public static PathShape forPath(List<String> strings) {
    if (strings.isEmpty()) {
      throw new IllegalArgumentException("forPath: empty list of arguments to Path.of");
    }
    // Like `Path.of`, omit empty strings.  `Path.of` uses the platform's separator, but using "/"
    // here is correct even for Windows, which treats "/" and "\" alike except in the prefix "\\?\".
    // Forming that prefix requires an argument that contains a backslash, for which the result is
    // UNKNOWN.
    StringJoiner joined = new StringJoiner("/");
    for (String s : strings) {
      if (!s.isEmpty()) {
        joined.add(s);
      }
    }
    return forPath(joined.toString());
  }

  /**
   * Returns a path shape of {@code new File(s)}.
   *
   * @param s a path string
   * @return a path shape of {@code new File(s)}; it is {@code UNKNOWN} if platforms might parse
   *     {@code s} differently
   */
  public static PathShape forFile(String s) {
    if (isPlatformDependent(s)) {
      return PathShape.UNKNOWN;
    }
    File file = new File(s);
    return PathShape.of(!file.getName().isEmpty(), file.getParent() != null);
  }

  /**
   * Returns true if Unix and Windows might parse the given path string differently. On Windows, but
   * not on Unix, a backslash is a separator, a colon can follow a drive letter, and two leading
   * slashes start a UNC path such as {@code //server/share}.
   *
   * @param s a path string
   * @return true if Unix and Windows might parse {@code s} differently
   */
  private static boolean isPlatformDependent(String s) {
    return s.indexOf('\\') != -1 || s.indexOf(':') != -1 || s.startsWith("//");
  }
}
