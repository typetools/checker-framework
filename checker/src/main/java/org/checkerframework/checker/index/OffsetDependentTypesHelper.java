package org.checkerframework.checker.index;

import com.sun.source.tree.MemberSelectTree;
import org.checkerframework.checker.index.upperbound.OffsetEquation;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.util.dependenttypes.DependentTypesError;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.framework.util.dependenttypes.DependentTypesTreeAnnotator;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Dependent type helper for array offset expressions. Each array offset expression can be the
 * addition or subtraction of several Java expressions. For example, {@code array.length - 1}.
 */
public class OffsetDependentTypesHelper extends DependentTypesHelper {
  public OffsetDependentTypesHelper(AnnotatedTypeFactory factory) {
    super(factory);
  }

  @Override
  protected @Nullable JavaExpression transform(JavaExpression javaExpr) {
    JavaExpression result = ValueCheckerUtils.optimize(javaExpr, factory);
    if (permitsUnrepresentableOffset()) {
      return result;
    }
    String expression = result.toString();
    if (!DependentTypesError.isExpressionError(expression)
        && OffsetEquation.createOffsetFromJavaExpression(expression).hasError()) {
      return createError(expression, "the offset is not representable, perhaps due to overflow");
    }
    return result;
  }

  /**
   * Returns true if an annotation may contain an expression that an {@link OffsetEquation} cannot
   * represent, such as {@code n + 2147483647 + 1}. If this method returns false, then such an
   * expression is an error, which is reported where the annotation is written.
   *
   * <p>This implementation returns false. A subclass should return true only if its type system does
   * not treat an annotation that contains such an expression as the top qualifier. If a declared
   * type were silently treated as top, then every value could be assigned to it.
   *
   * @return true if an annotation may contain an expression that an {@link OffsetEquation} cannot
   *     represent
   */
  protected boolean permitsUnrepresentableOffset() {
    return false;
  }

  @Override
  public TreeAnnotator createDependentTypesTreeAnnotator() {
    return new DependentTypesTreeAnnotator(factory, this) {
      @Override
      public Void visitMemberSelect(MemberSelectTree tree, AnnotatedTypeMirror type) {
        // UpperBoundTreeAnnotator changes the type of array.length to @LTEL("array").
        // If the DependentTypesTreeAnnotator tries to viewpoint-adapt it based on the
        // declaration of length, it will fail.
        if (TreeUtils.isArrayLengthAccess(tree)) {
          return null;
        }
        return super.visitMemberSelect(tree, type);
      }
    };
  }
}
