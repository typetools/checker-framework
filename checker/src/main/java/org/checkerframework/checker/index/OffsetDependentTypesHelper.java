package org.checkerframework.checker.index;

import com.sun.source.tree.MemberSelectTree;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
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
import org.plumelib.util.CollectionsP;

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
    return ValueCheckerUtils.optimize(javaExpr, factory);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation replaces each offset that an {@link OffsetEquation} cannot represent,
   * such as {@code n + 2147483647 + 1}, by an error, which is reported where the annotation is
   * written. Otherwise, a declared type that contains such an offset would silently be treated as
   * top, and every value could be assigned to it.
   *
   * <p>It checks only {@code offset} elements. Other elements are not necessarily offsets. For
   * example, the {@code value} element of {@code @LTLengthOf} is a sequence, which might be a
   * string concatenation such as {@code s + 2147483647 + 1}.
   */
  @Override
  protected AnnotationMirror buildAnnotation(
      AnnotationMirror originalAnno, Map<ExecutableElement, List<JavaExpression>> elementMap) {
    for (Map.Entry<ExecutableElement, List<JavaExpression>> entry : elementMap.entrySet()) {
      if (entry.getKey().getSimpleName().contentEquals("offset")) {
        entry.setValue(CollectionsP.mapList(this::checkOffset, entry.getValue()));
      }
    }
    return super.buildAnnotation(originalAnno, elementMap);
  }

  /**
   * Returns the given offset, or an error if an {@link OffsetEquation} cannot represent it.
   *
   * @param offset an offset expression, or an expression error
   * @return {@code offset}, or an error if {@code offset} is not representable
   */
  private JavaExpression checkOffset(JavaExpression offset) {
    String expression = offset.toString();
    if (!DependentTypesError.isExpressionError(expression)
        && OffsetEquation.createOffsetFromJavaExpression(expression).hasError()) {
      return createError(expression, "the offset is not representable, perhaps due to overflow");
    }
    return offset;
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
