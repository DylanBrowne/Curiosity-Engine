package com.curiosityengine.pipeline.osm;

import java.nio.file.Path;

/** Narrows an OpenStreetMap extract down to the features we may need. */
interface ExtractFilter {

    /**
     * Reads the two input files of {@link FilterFiles} from the run folder and writes the three
     * output files into it.
     *
     * @param extract the extract, directly inside the cache directory
     * @param runDir  an existing folder, directly inside the cache directory
     * @throws IllegalArgumentException if one of them is somewhere else
     * @throws IllegalStateException    if the filter fails, takes too long or is interrupted. The
     *                                  output files may then be missing or incomplete
     */
    void run(Path extract, Path runDir);
}
