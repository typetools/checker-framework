package org.checkerframework.dataflow.expression;

import com.sun.tools.javac.code.Symbol.VarSymbol;
import java.util.Objects;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.ElementUtils;

/**
 * A formal parameter, represented by its 1-based index.
 *
 * <p>By contrast, {@link LocalVariable} represents a formal parameter expressed using its name.
 */
public class FormalParameter extends JavaExpression {

  /** The 1-based index. */
  protected final int index;

  /** The element for this formal parameter. */
  protected final VariableElement element;

  /**
   * Creates a FormalParameter.
   *
   * @param index the 1-based index
   * @param element the element for the formal parameter
   */
  public FormalParameter(int index, VariableElement element) {
    super(ElementUtils.getType(element));
    this.index = index;
    this.element = element;
  }

  /**
   * Returns the 1-based index of this formal parameter.
   *
   * @return the 1-based index of this formal parameter
   */
  public int getIndex() {
    return index;
  }

  /**
   * Returns the element for this variable.
   *
   * @return the element for this variable
   */
  public VariableElement getElement() {
    return element;
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    // Only an assignment to this formal parameter changes its value.  The parameter can also be
    // represented as a `LocalVariable`, which is not `equals` to a `FormalParameter`.
    if (other instanceof LocalVariable local) {
      return LocalVariable.sameElement(element, local.getElement());
    }
    return this.equals(other);
  }

  @Override
  public boolean isAssignableByOtherCode() {
    return false;
  }

  @Override
  public boolean isModifiableByOtherCode() {
    return false;
  }

  @Override
  public boolean isDeterministic(AnnotationProvider provider) {
    return true;
  }

  @Override
  public String toString() {
    return "#" + index;
  }

  @Override
  public String toStringDebug() {
    return super.toStringDebug()
        + " [element="
        + element
        + ", owner="
        + ((VarSymbol) element).owner
        + "]";
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof FormalParameter other)) {
      return false;
    }

    return this.index == other.index && LocalVariable.sameElement(this.element, other.element);
  }

  @Override
  public int hashCode() {
    VarSymbol vs = (VarSymbol) element;
    // Hash the same fields that `equals()` compares (via `LocalVariable.sameElement()`),
    // mirroring `LocalVariable.hashCode()`.
    return Objects.hash(index, vs.pos, vs.name, vs.owner);
  }

  @Override
  public boolean syntacticEquals(JavaExpression je) {
    if (!(je instanceof FormalParameter other)) {
      return false;
    }
    return index == other.index;
  }

  @Override
  public boolean containsSyntacticEqualJavaExpression(JavaExpression other) {
    return syntacticEquals(other);
  }

  @SuppressWarnings("unchecked") // generic cast
  @Override
  public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {
    return getClass() == clazz ? (T) this : null;
  }

  @Override
  public <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p) {
    return visitor.visitFormalParameter(this, p);
  }
}
