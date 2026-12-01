package org.checkerframework.dataflow.cfg.builder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.type.TypeMirror;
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
    // Work up from the innermost frame until the exception is known to be caught.
    Set<Label> labels = new ArraySet<>(1);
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
   * @param thrown a type of exception, such as {@code java.io.IOException}
   * @return where control might transfer when {@code thrown} is thrown, other than finally blocks
   */
  public Set<Label> possibleLabelsPastFinally(TypeMirror thrown) {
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
   * Returns the value of {@link TryFinallyFrame#getSeparateCopies} for {@code thrown}, for each
   * finally block that an exception of type {@code thrown} reaches before it reaches the labels
   * that {@link #possibleLabelsPastFinally} returns. The values are in order from the innermost
   * finally block outward.
   *
   * @param thrown a type of exception, such as {@code java.io.IOException}
   * @return for each finally block that {@code thrown} reaches, the value of its predicate for
   *     {@code thrown}
   */
  public List<Boolean> separateCopiesPastFinally(TypeMirror thrown) {
    List<Boolean> result = new ArrayList<>(1);
    Set<Label> labels = new ArraySet<>(1);
    for (TryFrame frame : frames) {
      if (frame instanceof TryFinallyFrame finallyFrame) {
        result.add(finallyFrame.getSeparateCopies().test(thrown));
      } else if (frame.possibleLabels(thrown, labels)) {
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
