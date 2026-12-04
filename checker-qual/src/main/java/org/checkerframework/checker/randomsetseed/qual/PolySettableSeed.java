package org.checkerframework.checker.randomsetseed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.PolymorphicQualifier;

/**
 * A polymorphic qualifier for the RandomSetSeed hierarchy.
 *
 * <p>For example, if a method's formal parameter and result are both {@code @PolySettableSeed},
 * then the result is {@code @SettableSeed} at each call whose argument is {@code @SettableSeed}.
 *
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 * @checker_framework.manual #qualifier-polymorphism Qualifier polymorphism
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@PolymorphicQualifier(MaybeSettableSeed.class)
public @interface PolySettableSeed {}
