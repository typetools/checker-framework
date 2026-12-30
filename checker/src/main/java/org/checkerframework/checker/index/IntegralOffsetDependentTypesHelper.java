package org.checkerframework.checker.index;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.javacutil.TypesUtils;

/**
 * An {@link OffsetDependentTypesHelper} that treats a floating-point expression as an error.
 *
 * <p>An {@link org.checkerframework.checker.index.upperbound.OffsetEquation} uses algebraic
 * identities, which floating-point arithmetic does not satisfy because it rounds. For example,
 * {@code d + (1 - d)} is 0 if {@code d} is 1e20. The expressions must be checked here because an
 * annotation contains strings, which lack type information.
 */
public class IntegralOffsetDependentTypesHelper extends OffsetDependentTypesHelper {

  /**
   * Creates an {@code IntegralOffsetDependentTypesHelper}.
   *
   * @param factory the type factory
   */
  public IntegralOffsetDependentTypesHelper(AnnotatedTypeFactory factory) {
    super(factory);
  }

  @Override
  protected @Nullable JavaExpression transform(JavaExpression javaExpr) {
    if (TypesUtils.isFloatingPoint(javaExpr.getType())) {
      return createError(javaExpr.toString(), "a floating-point expression is not permitted");
    }
    return super.transform(javaExpr);
  }
}
