package org.checkerframework.framework.qual;

import java.lang.annotation.Annotation;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A meta-annotation that indicates that an annotation E is a conditional postcondition annotation,
 * i.e., E is a type-specialized version of {@link EnsuresQualifierIf} or {@link
 * EnsuresQualifierIf.List}.
 *
 * <ul>
 *   <li>If E is a type-specialized version of {@link EnsuresQualifierIf}, it must have
 *       <ul>
 *         <li>an element {@code expression} that is an array of {@code String}s, analogous to
 *             {@link EnsuresQualifierIf#expression()}, and
 *         <li>an element {@code result} with the same meaning as {@link
 *             EnsuresQualifierIf#result()}.
 *       </ul>
 *   <li>If E is a type-specialized version of {@link EnsuresQualifierIf.List}, it must be named
 *       {@code List} and be nested within the definition of a conditional postcondition annotation
 *       A. Its only element must be {@code value}, whose type is array of A, analogous to {@link
 *       EnsuresQualifierIf.List#value()}.
 * </ul>
 *
 * <p>The established postcondition P has type specified by the {@code qualifier} field of this
 * annotation. If the annotation E has elements annotated by {@link QualifierArgument}, their values
 * are copied to the arguments (elements) of annotation P with the same names. Different element
 * names can be used in E and P, if a {@link QualifierArgument} in E gives the name of the
 * corresponding element in P.
 *
 * <p>For example, the following code declares a conditional postcondition annotation for the {@link
 * org.checkerframework.common.value.qual.MinLen} qualifier:
 *
 * <pre><code>
 * {@literal @}ConditionalPostconditionAnnotation(qualifier = MinLen.class)
 * {@literal @}Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
 * public {@literal @}interface EnsuresMinLenIf {
 *   String[] expression();
 *   boolean result();
 *   {@literal @}QualifierArgument("value")
 *   int targetValue() default 0;
 * }
 * </code></pre>
 *
 * The {@code expression} element holds the expressions to which the qualifier applies, and {@code
 * targetValue} holds the value for the {@code value} argument of {@link
 * org.checkerframework.common.value.qual.MinLen}.
 *
 * <p>The following code then uses the annotation on a method that ensures that {@code field} is
 * {@code @MinLen(4)} upon returning {@code true}.
 *
 * <pre><code>
 * {@literal @}EnsuresMinLenIf(expression = "field", result = true, targetValue = 4)
 * public boolean isFieldBool() {
 *   return field == "true" || field == "false";
 * }
 * </code></pre>
 *
 * @see EnsuresQualifier
 * @see QualifierArgument
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.ANNOTATION_TYPE})
public @interface ConditionalPostconditionAnnotation {
  /**
   * The qualifier that will be established as a postcondition. There is no point in using the top
   * qualifier, which would have no effect because every expression has the top type (and possibly
   * some more refined type). Establishing more refined types is the point of a pre- or
   * post-condition annotation.
   *
   * <p>This element is analogous to {@link EnsuresQualifierIf#qualifier()}.
   *
   * @return the qualifier that will be established as a postcondition
   */
  Class<? extends Annotation> qualifier();
}
