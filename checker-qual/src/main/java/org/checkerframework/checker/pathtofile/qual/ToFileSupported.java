package org.checkerframework.checker.pathtofile.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.DefaultQualifierInHierarchy;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * The bottom qualifier of the PathToFile type system.
 *
 * <p>On a {@link java.nio.file.Path}, calling {@link java.nio.file.Path#toFile() toFile()} does not
 * throw {@link UnsupportedOperationException}. An example is a path that {@link
 * java.nio.file.Path#of(String, String...) Path.of(String, String...)} returns, which belongs to
 * the default file system.
 *
 * <p>On a {@link java.nio.file.FileSystem}, every path that the file system produces supports
 * {@code toFile()}. In practice, that file system is the default file system, which {@link
 * java.nio.file.FileSystems#getDefault()} returns.
 *
 * <p>This is the default qualifier, except for the locations that {@link MaybeToFileSupported}
 * documents.
 *
 * @checker_framework.manual #pathtofile-checker PathToFile Checker
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf(MaybeToFileSupported.class)
@DefaultQualifierInHierarchy
public @interface ToFileSupported {}
