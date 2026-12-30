package org.checkerframework.framework.qual;

import java.lang.annotation.Annotation;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A meta-annotation that indicates that an annotation R is a precondition annotation, i.e., R is a
 * type-specialized version of {@link RequiresQualifier} or of {@link RequiresQualifier.List}. The
 * value {@code qualifier} that is necessary for a precondition specified with {@link
 * RequiresQualifier} is specified here with the value {@code qualifier}.
 *
 * <ul>
 *   <li>If R is a type-specialized version of {@link RequiresQualifier}, its {@code value} element
 *       must be an array of {@code String}s, analogous to {@link RequiresQualifier#expression()}.
 *   <li>If R is a type-specialized version of {@link RequiresQualifier.List}, it must be named
 *       {@code List} and be nested within the definition of a precondition annotation A. Its only
 *       element must be {@code value}, whose type is array of A, analogous to {@link
 *       RequiresQualifier.List#value()}.
 * </ul>
 *
 * <p>The established precondition P has type specified by the {@code qualifier} field of this
 * annotation. If the annotation R has elements annotated by {@link QualifierArgument}, their values
 * are copied to the arguments (elements) of annotation P with the same names. Different element
 * names can be used in R and P, if a {@link QualifierArgument} in R gives the name of the
 * corresponding element in P.
 *
 * <p>For example, the following code declares a precondition annotation for the {@link
 * org.checkerframework.common.value.qual.MinLen} qualifier:
 *
 * <pre><code>
 *  {@literal @}PreconditionAnnotation(qualifier = MinLen.class)
 *  {@literal @}Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
 *  public {@literal @}interface RequiresMinLen {
 *    String[] value();
 *    {@literal @}QualifierArgument("value")
 *    int targetValue() default 0;
 *  }
 * </code></pre>
 *
 * The {@code value} element holds the expressions to which the qualifier applies, and {@code
 * targetValue} holds the value for the {@code value} argument of {@link
 * org.checkerframework.common.value.qual.MinLen}.
 *
 * <p>The following code then uses the annotation on a method that requires {@code field} to be
 * {@code @MinLen(2)} upon entry.
 *
 * <pre><code>
 *  {@literal @}RequiresMinLen(value = "field", targetValue = 2)
 *  public char getThirdCharacter() {
 *    return field.charAt(2);
 *  }
 * </code></pre>
 *
 * @see RequiresQualifier
 * @see QualifierArgument
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.ANNOTATION_TYPE})
public @interface PreconditionAnnotation {
  /**
   * The qualifier that must be established as a precondition. There is no point in using the top
   * qualifier, which would have no effect because every expression has the top type (and possibly
   * some more refined type). Establishing more refined types is the point of a pre- or
   * post-condition annotation.
   *
   * <p>This element is analogous to {@link RequiresQualifier#qualifier()}.
   *
   * @return the qualifier that must be established as a precondition
   */
  Class<? extends Annotation> qualifier();
}
