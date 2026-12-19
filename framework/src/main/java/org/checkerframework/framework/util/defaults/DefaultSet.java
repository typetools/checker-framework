package org.checkerframework.framework.util.defaults;

import java.util.TreeSet;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Replaceable;
import org.checkerframework.checker.modifiability.qual.SeqUngrowable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.plumelib.util.StringsP;

/**
 * An ordered set of Defaults (see {@link Default}). This class provides a little syntactic sugar
 * and a better toString over TreeSet.
 */
@SuppressWarnings("serial")
@SeqUngrowable class DefaultSet extends TreeSet<Default> {

  /** Creates a DefaultSet. */
  public @Growable @Shrinkable @Replaceable @IteratorPolyMod DefaultSet() {
    super(Default::compareTo);
  }

  @Override
  public String toString() {
    return "DefaultSet( " + StringsP.join(", ", this) + " )";
  }
}
