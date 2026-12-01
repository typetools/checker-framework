package org.checkerframework.dataflow.cfg.builder;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.UnionType;
import javax.lang.model.util.Types;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.CollectionsP;

/**
 * A TryFinallyFrame applies to exceptions of any type. It designates a separate label as the
 * destination of each type of exception that reaches it. The label is the entry of a finally-block
 * copy that rethrows that type, and possibly other types, after the copy completes normally.
 *
 * <p>A type reaches a TryFinallyFrame if, while the frame is on the try stack, the CFG builder
 * creates a node that it records as possibly throwing that exact type, and no frame nearer the top
 * of the try stack is certain to catch the type. For example, the CFG builder records a method
 * invocation as possibly throwing each type in the method's {@code throws} clause, plus {@code
 * java.lang.RuntimeException} and {@code java.lang.Error}. A subtype of a type that reaches the
 * frame does not reach the frame unless some node is recorded as throwing the subtype itself. For
 * example, if the only node in a try block is an invocation of a static method that has no {@code
 * throws} clause, then {@code java.lang.RuntimeException} and {@code java.lang.Error} reach the
 * frame, but {@code java.lang.NullPointerException} does not.
 */
/*package-private*/ class TryFinallyFrame implements TryFrame {
  /** The type utilities, used to give each type a single label. */
  protected final Types types;

  /**
   * A label for each type of exception that reaches this frame (as defined in the documentation of
   * {@link TryFinallyFrame}). No two keys are the same type according to {@link
   * #isSameExceptionType}. {@link TypeMirror#equals} is not a reliable test, because two {@code
   * TypeMirror} objects that represent the same type can be unequal; therefore, look up a type by
   * comparing it to each key with {@link #isSameExceptionType}, not with {@link Map#get}.
   *
   * <p>The keys are in a deterministic order, so the CFG is the same on every run.
   *
   * <p>The map contains few entries, so it is an {@link ArrayMap}. The types that reach a frame
   * are:
   *
   * <ul>
   *   <li>{@code java.lang.RuntimeException} and {@code java.lang.Error}, which every invocation is
   *       recorded as possibly throwing;
   *   <li>a few other unchecked types such as {@code java.lang.NullPointerException} and {@code
   *       java.lang.ArithmeticException};
   *   <li>the checked exceptions in the {@code throws} clauses of the invoked methods and
   *       constructors; and
   *   <li>the static types of the expressions in {@code throw} statements, such as {@code
   *       java.io.IOException} for {@code throw new IOException()}.
   * </ul>
   *
   * <p>The finally-block copies of nested finally blocks rethrow types of these same kinds.
   */
  private final Map<TypeMirror, Label> exceptionLabels = new ArrayMap<>();

  /**
   * Two types of exceptions on which this predicate differs never share a copy of this frame's
   * finally block. The CFG builder uses it when a copy's edges depend on the types that the copy
   * rethrows.
   */
  private final Predicate<TypeMirror> separateCopies;

  /**
   * Constructs a TryFinallyFrame whose finally-block copies have the same edges, whatever types
   * they rethrow.
   *
   * @param types a type utility object
   */
  public TryFinallyFrame(Types types) {
    this(types, type -> false);
  }

  /**
   * Constructs a TryFinallyFrame.
   *
   * @param types a type utility object
   * @param separateCopies two types of exceptions on which this predicate differs never share a
   *     copy of this frame's finally block
   */
  public TryFinallyFrame(Types types, Predicate<TypeMirror> separateCopies) {
    this.types = types;
    this.separateCopies = separateCopies;
  }

  /**
   * Returns the predicate on which two types of exceptions must agree in order to share a copy of
   * this frame's finally block.
   *
   * @return the predicate on which two types of exceptions must agree in order to share a copy of
   *     this frame's finally block
   */
  public Predicate<TypeMirror> getSeparateCopies() {
    return separateCopies;
  }

  @Override
  public String toString() {
    return "TryFinallyFrame: exceptionLabels: " + exceptionLabels;
  }

  @Override
  public boolean possibleLabels(TypeMirror thrown, Set<Label> labels) {
    labels.add(labelFor(thrown));
    return true;
  }

  /**
   * Returns the label for the given type of exception, creating a new label if the type has none.
   *
   * @param thrown a type of exception that reaches this frame
   * @return the label for {@code thrown}
   */
  private Label labelFor(TypeMirror thrown) {
    for (Map.Entry<TypeMirror, Label> entry : exceptionLabels.entrySet()) {
      if (isSameExceptionType(entry.getKey(), thrown)) {
        return entry.getValue();
      }
    }
    Label result = new Label();
    exceptionLabels.put(thrown, result);
    return result;
  }

  /**
   * Returns true if the two types of exceptions are the same type. A union type, such as the type
   * {@code IOException | SQLException} of a multi-catch parameter, is the same as another union
   * type with the same alternatives, and is never the same as a type that is not a union type.
   * {@link Types#isSameType} is not used to compare a union type, because it can compare the least
   * upper bound of the alternatives, such as {@code Exception}, instead of the alternatives.
   *
   * @param type1 a type of exception
   * @param type2 a type of exception
   * @return true if {@code type1} and {@code type2} are the same type
   */
  private boolean isSameExceptionType(TypeMirror type1, TypeMirror type2) {
    boolean isUnion1 = type1.getKind() == TypeKind.UNION;
    boolean isUnion2 = type2.getKind() == TypeKind.UNION;
    if (isUnion1 != isUnion2) {
      return false;
    }
    if (!isUnion1) {
      return types.isSameType(type1, type2);
    }
    List<? extends TypeMirror> alternatives1 = ((UnionType) type1).getAlternatives();
    List<? extends TypeMirror> alternatives2 = ((UnionType) type2).getAlternatives();
    return containsAllAlternatives(alternatives1, alternatives2)
        && containsAllAlternatives(alternatives2, alternatives1);
  }

  /**
   * Returns true if each type in {@code subset} is the same type as some type in {@code superset}.
   *
   * @param superset the alternatives of a union type
   * @param subset the alternatives of another union type
   * @return true if each type in {@code subset} is the same type as some type in {@code superset}
   */
  private boolean containsAllAlternatives(
      List<? extends TypeMirror> superset, List<? extends TypeMirror> subset) {
    for (TypeMirror alternative : subset) {
      if (!CollectionsP.anyMatch(superset, t -> types.isSameType(t, alternative))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns a map from each type of exception that reaches this frame to its label.
   *
   * @return a map from each type of exception that reaches this frame to its label
   */
  public Map<TypeMirror, Label> getExceptionLabels() {
    return Collections.unmodifiableMap(exceptionLabels);
  }
}
