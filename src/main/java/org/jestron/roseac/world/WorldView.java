package org.jestron.roseac.world;

/** Fizik motorunun dunyaya baktigi arayuz. */
public interface WorldView {

    BlockInfo at(int x, int y, int z);

    boolean loaded(int blockX, int blockZ);
}
