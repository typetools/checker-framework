package org.checkerframework.checker.pathtofile.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.PolymorphicQualifier;

/**
 * A polymorphic qualifier for the PathToFile type system.
 *
 * <p>Use it on a method whose result is on the same file system as an argument. For example, {@link
 * java.nio.file.Path#getParent()} returns a path on the same file system as its receiver, so its
 * signature is {@code @PolyToFileSupported Path getParent(@PolyToFileSupported Path this)}.
 *
 * @checker_framework.manual #pathtofile-checker PathToFile Checker
 * @checker_framework.manual #qualifier-polymorphism Qualifier polymorphism
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@PolymorphicQualifier(MaybeToFileSupported.class)
public @interface PolyToFileSupported {}
