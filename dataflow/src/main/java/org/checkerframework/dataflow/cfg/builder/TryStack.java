package org.checkerframework.dataflow.cfg.builder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.UnionType;
import org.plumelib.util.ArraySet;

/**
 * An exception stack represents the set of all try-catch blocks in effect at a given point in a
 * program. It maps an exception type to a set of Labels and it maps a block exit (via return or
 * fall-through) to a single Label.
 */
/*package-private*/ class TryStack {
  /** The exit label. */
  protected final Label exitLabel;

  /** The try frames. */
  protected final ArrayDeque<TryFrame> frames;

  /**
   * Constructs a TryStack.
   *
   * @param exitLabel exit label
   */
  public TryStack(Label exitLabel) {
    this.exitLabel = exitLabel;
    this.frames = new ArrayDeque<>();
  }

  /**
   * Pushes a new frame.
   *
   * @param frame the frame to push
   */
  public void pushFrame(TryFrame frame) {
    frames.addFirst(frame);
  }

  /** Pops a frame. */
  public void popFrame() {
    frames.removeFirst();
  }

  /**
   * Returns the set of possible {@link Label}s where control might transfer when an exception of
   * the given type is thrown.
   *
   * @param thrown an exception
   * @return where control might transfer when {@code thrown} is thrown
   */
  public Set<Label> possibleLabels(TypeMirror thrown) {
    Set<Label> labels = new ArraySet<>(1);
    if (thrown.getKind() == TypeKind.UNION) {
      // Route each alternative separately, so that an alternative that a catch block handles does
      // not reach the enclosing frames that only the other alternatives reach.
      for (TypeMirror alternative : ((UnionType) thrown).getAlternatives()) {
        labels.addAll(possibleLabels(alternative));
      }
      return labels;
    }
    // Work up from the innermost frame until the exception is known to be caught.
    for (TryFrame frame : frames) {
      if (frame.possibleLabels(thrown, labels)) {
        return labels;
      }
    }
    labels.add(exitLabel);
    return labels;
  }

  /**
   * Returns the set of possible {@link Label}s where control might transfer when an exception of
   * the given type is thrown, looking past finally blocks. Each label is the entry of a catch block
   * or the exit label. If the exception reaches a finally block, then the result contains the
   * labels to which the finally block rethrows it, rather than the entry of the finally block.
   *
   * @param thrown a type of exception, such as {@code java.io.IOException}; not a union type,
   *     because it is a type that reaches a {@link TryFinallyFrame}
   * @return where control might transfer when {@code thrown} is thrown, other than finally blocks
   */
  public Set<Label> possibleLabelsPastFinally(TypeMirror thrown) {
    assert thrown.getKind() != TypeKind.UNION
        : "union type passed to possibleLabelsPastFinally: " + thrown;
    Set<Label> labels = new ArraySet<>(1);
    for (TryFrame frame : frames) {
      if (!(frame instanceof TryFinallyFrame) && frame.possibleLabels(thrown, labels)) {
        return labels;
      }
    }
    labels.add(exitLabel);
    return labels;
  }

  /**
   * Returns the value of {@link TryFinallyFrame#getCopyDiscriminator} on the given type of
   * exception, for each finally block that an exception of that type might reach, from the
   * innermost to the outermost. The result stops at the first frame that is not a finally block and
   * that is certain to catch the exception.
   *
   * @param thrown a type of exception, such as {@code java.io.IOException}; not a union type,
   *     because it is a type that reaches a {@link TryFinallyFrame}
   * @return the value of the copy discriminator of each finally block that {@code thrown} might
   *     reach
   */
  public List<Boolean> copyDiscriminatorsPastFinally(TypeMirror thrown) {
    assert thrown.getKind() != TypeKind.UNION
        : "union type passed to copyDiscriminatorsPastFinally: " + thrown;
    List<Boolean> result = new ArrayList<>();
    // possibleLabels requires a set, but this method does not use the labels.
    Set<Label> unusedLabels = new ArraySet<>(1);
    for (TryFrame frame : frames) {
      if (frame instanceof TryFinallyFrame finallyFrame) {
        result.add(finallyFrame.getCopyDiscriminator().test(thrown));
      } else if (frame.possibleLabels(thrown, unusedLabels)) {
        break;
      }
    }
    return result;
  }

  @Override
  public String toString() {
    StringJoiner sj = new StringJoiner(System.lineSeparator());
    sj.add("TryStack: exitLabel: " + this.exitLabel);
    if (this.frames.isEmpty()) {
      sj.add("No TryFrames.");
    }
    for (TryFrame tf : this.frames) {
      sj.add(tf.toString());
    }
    return sj.toString();
  }
}
