package org.checkerframework.checker.pathtofile;

import java.nio.file.FileSystem;
import java.nio.file.Path;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.RelevantJavaTypes;
import org.checkerframework.framework.source.SuppressWarningsPrefix;

/**
 * A type-checker that warns, at compile time, if a program might throw {@link
 * UnsupportedOperationException} at run time due to calling {@link Path#toFile()} on a path that
 * does not belong to the default file system, such as a path in a zip file system.
 *
 * @checker_framework.manual #pathtofile-checker PathToFile Checker
 */
@RelevantJavaTypes({Path.class, FileSystem.class})
@SuppressWarningsPrefix("pathtofile")
public class PathToFileChecker extends BaseTypeChecker {
  /** Creates a PathToFileChecker. */
  public PathToFileChecker() {}
}
