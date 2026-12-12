package com.moviro

import com.moviro.lib.ninekmovies.*
import com.moviro.lib.bdhosts.*

class NineKMoviesOrgProvider : NineKMoviesProvider() {
    override var mainUrl = "https://9kmovies.org"
    override var name = "9kMovies Org"
}
