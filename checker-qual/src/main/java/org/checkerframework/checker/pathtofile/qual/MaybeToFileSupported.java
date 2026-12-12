package org.checkerframework.checker.pathtofile.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.DefaultFor;
import org.checkerframework.framework.qual.SubtypeOf;
import org.checkerframework.framework.qual.TypeUseLocation;

/**
 * The top qualifier of the PathToFile type system.
 *
 * <p>On a {@link java.nio.file.Path}, calling {@link java.nio.file.Path#toFile() toFile()} might
 * throw {@link UnsupportedOperationException}, because the path might belong to a file system other
 * than the default file system, such as a zip file system.
 *
 * <p>On a {@link java.nio.file.FileSystem}, some path that the file system produces might not
 * support {@code toFile()}.
 *
 * <p>This is the default qualifier for receivers. The PathToFile Checker also makes it the default
 * for each strict supertype of {@code Path} (such as {@code Object} and {@code Iterable}) and for
 * {@code FileSystem} and each of its subtypes.
 *
 * @checker_framework.manual #pathtofile-checker PathToFile Checker
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf({})
@DefaultFor(TypeUseLocation.RECEIVER)
public @interface MaybeToFileSupported {}
