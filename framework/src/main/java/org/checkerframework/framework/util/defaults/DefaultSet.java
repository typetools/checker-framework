package org.checkerframework.framework.util.defaults;

import java.util.Collection;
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

  /** The empty DefaultSet. It is shared and immutable, because it is handed out to many callers. */
  @SuppressWarnings({
    "modifiability:assignment", // an anonymous class instantiation has the top type
    "modifiability:override.receiver" // EMPTY is unmodifiable
  })
  public static final DefaultSet EMPTY =
      new DefaultSet() {
        @Override
        public boolean add(Default def) {
          throw new UnsupportedOperationException("DefaultSet.EMPTY is immutable");
        }

        // TreeSet.addAll does not always delegate to add, so override addAll too.
        @Override
        public boolean addAll(Collection<? extends Default> defaults) {
          throw new UnsupportedOperationException("DefaultSet.EMPTY is immutable");
        }
      };
}
