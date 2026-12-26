package org.checkerframework.framework.testchecker.treelessconversion;

import org.checkerframework.common.basetype.BaseTypeChecker;

/**
 * A checker whose dataflow analysis also analyzes each boxing or unboxing conversion of the CFG as
 * a call without a tree, as a custom CFG might contain, with an empty store. It tests that dataflow
 * gives such a call a value even though the store has no value for it.
 */
public class TreelessConversionChecker extends BaseTypeChecker {}
