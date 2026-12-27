package org.checkerframework.checker.collectionownership.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * An expression of type {@code @NotOwningCollection} is a reference to a resource collection that
 * might not own the underlying collection. Therefore, it can perform only certain safe operations:
 * it can insert only elements that are definitely not owning, and it cannot discard elements, as
 * {@code Collection.clear()} does. It may remove or replace an element and return it, as {@code
 * Queue.poll()} and {@code List.set()} do; the caller then owns the returned element. A replacement
 * element is inserted, so it must be definitely not owning.
 *
 * @checker_framework.manual #resource-leak-checker Resource Leak Checker
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf({})
public @interface NotOwningCollection {}
