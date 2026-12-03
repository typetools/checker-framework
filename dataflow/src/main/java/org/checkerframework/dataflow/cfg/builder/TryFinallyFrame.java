package org.checkerframework.dataflow.cfg.builder;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.ArrayMap;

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
   * TypesUtils#isSameExceptionType}. {@link TypeMirror#equals} is not a reliable test, because two
   * {@code TypeMirror} objects that represent the same type can be unequal; therefore, look up a
   * type by comparing it to each key with {@link TypesUtils#isSameExceptionType}, not with {@link
   * Map#get}.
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
  private final Predicate<TypeMirror> copyDiscriminator;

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
   * @param copyDiscriminator two types of exceptions on which this predicate differs never share a
   *     copy of this frame's finally block
   */
  public TryFinallyFrame(Types types, Predicate<TypeMirror> copyDiscriminator) {
    this.types = types;
    this.copyDiscriminator = copyDiscriminator;
  }

  /**
   * Returns the predicate that assigns types of exceptions to different copies of this frame's
   * finally block: two types of exceptions on which the predicate differs never share a copy.
   *
   * @return the predicate that assigns types of exceptions to different copies of this frame's
   *     finally block: two types of exceptions on which the predicate differs never share a copy
   */
  public Predicate<TypeMirror> getCopyDiscriminator() {
    return copyDiscriminator;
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
      if (TypesUtils.isSameExceptionType(entry.getKey(), thrown, types)) {
        return entry.getValue();
      }
    }
    Label result = new Label();
    exceptionLabels.put(thrown, result);
    return result;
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
