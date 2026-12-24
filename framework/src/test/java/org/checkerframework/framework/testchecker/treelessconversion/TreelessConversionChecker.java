package org.checkerframework.framework.testchecker.treelessconversion;

import org.checkerframework.common.basetype.BaseTypeChecker;

/**
 * A checker whose dataflow analysis also analyzes each boxing or unboxing conversion of the CFG as
 * a call without a tree, as a custom CFG might contain, with an empty store. It tests that dataflow
 * gives such a call a value without looking it up in the store or storing a value for it.
 */
public class TreelessConversionChecker extends BaseTypeChecker {}
