package io.github.imafdi.hum

/**
 * Artists to offer in the setup, by language. Those in one group sound alike, so picking one brings up the others.
 * A hand-made list: YouTube has no "similar artists", and guessing from its mixes gives film names and labels.
 */
object ArtistGuide {
    val languages = listOf(
        "Hindi" to "हिन्दी",
        "Punjabi" to "ਪੰਜਾਬੀ",
        "English" to "English",
        "Urdu" to "اردو",
        "Tamil" to "தமிழ்",
        "Telugu" to "తెలుగు",
        "Bengali" to "বাংলা",
        "Marathi" to "मराठी",
    )

    val groups: Map<String, List<List<String>>> = mapOf(
        "Hindi" to listOf(
            listOf("Arijit Singh", "Atif Aslam", "Jubin Nautiyal", "Armaan Malik", "Darshan Raval", "Vishal Mishra"),
            listOf("Shreya Ghoshal", "Sunidhi Chauhan", "Neha Kakkar", "Jonita Gandhi"),
            listOf("Pritam", "A. R. Rahman", "Mohit Chauhan", "KK"),
            listOf("Anuv Jain", "Prateek Kuhad", "Aditya Rikhari", "The Local Train"),
            listOf("Badshah", "Yo Yo Honey Singh", "Raftaar", "Divine"),
            listOf("Kishore Kumar", "Lata Mangeshkar", "Mohammed Rafi", "Asha Bhosle"),
            listOf("Kumar Sanu", "Udit Narayan", "Alka Yagnik", "Sonu Nigam"),
        ),
        "Punjabi" to listOf(
            listOf("Diljit Dosanjh", "Karan Aujla", "AP Dhillon", "Shubh", "Sidhu Moose Wala"),
            listOf("Guru Randhawa", "Jass Manak", "Harrdy Sandhu", "B Praak"),
            listOf("Satinder Sartaaj", "Amrinder Gill", "Gurdas Maan"),
        ),
        "English" to listOf(
            listOf("Taylor Swift", "Ed Sheeran", "Adele", "Olivia Rodrigo"),
            listOf("The Weeknd", "Drake", "Bruno Mars", "Post Malone"),
            listOf("Coldplay", "Imagine Dragons", "Arctic Monkeys", "Linkin Park"),
            listOf("Billie Eilish", "Dua Lipa", "Lana Del Rey", "Ariana Grande"),
            listOf("Eminem", "Kendrick Lamar", "Travis Scott"),
        ),
        "Urdu" to listOf(
            listOf("Ali Sethi", "Hasan Raheem", "Asim Azhar", "Young Stunners"),
            listOf("Nusrat Fateh Ali Khan", "Rahat Fateh Ali Khan", "Abida Parveen"),
            listOf("Jagjit Singh", "Mehdi Hassan", "Ghulam Ali"),
        ),
        "Tamil" to listOf(
            listOf("Anirudh Ravichander", "Yuvan Shankar Raja", "Harris Jayaraj", "Santhosh Narayanan"),
            listOf("Sid Sriram", "Pradeep Kumar", "Chinmayi"),
            listOf("Ilaiyaraaja", "S. P. Balasubrahmanyam", "K. J. Yesudas"),
        ),
        "Telugu" to listOf(
            listOf("Devi Sri Prasad", "Thaman S", "Anirudh Ravichander"),
            listOf("Sid Sriram", "Anurag Kulkarni", "Chinmayi"),
            listOf("S. P. Balasubrahmanyam", "K. S. Chithra"),
        ),
        "Bengali" to listOf(
            listOf("Anupam Roy", "Rupam Islam", "Arijit Singh"),
            listOf("Fossils", "Chandrabindoo", "Cactus"),
            listOf("Hemanta Mukherjee", "Manna Dey"),
        ),
        "Marathi" to listOf(
            listOf("Ajay-Atul", "Avadhoot Gupte", "Shreya Ghoshal"),
            listOf("Suresh Wadkar", "Lata Mangeshkar"),
        ),
    )

    /** Channel pictures looked up beforehand, so that opening the setup doesn't send YouTube dozens of requests. */
    val photos: Map<String, String> = mapOf(
        "Ali Sethi" to "https://yt3.ggpht.com/Pkk2qRV5e-TvdaGAyEEpQHu7ZEbX5tVoaGB7ymuir71PPgUPV4cx-hg0XoNKP45w-5_eeQQghg=s176-c-k-c0x00ffffff-no-rj-mo",
        "Anuv Jain" to "https://yt3.ggpht.com/jD_fMyavCIO4L4N8PYYTBmR5_BbZmczV5dzOjvuWH4z3XQ1kjJm5HAhyEmQk2xD90dlPUo1DX7o=s176-c-k-c0x00ffffff-no-rj-mo",
        "Arctic Monkeys" to "https://yt3.ggpht.com/LwqWjGUFrrBLB45N0FdHOuOqY0i223YqVds0tkQkk8dSJccj0L2uWJjbx1kxOJY47eUqP0Gx=s176-c-k-c0x00ffffff-no-rj-mo",
        "Asim Azhar" to "https://yt3.ggpht.com/ElAl2GDXRcHmXa2pFSMQ6L2et1EjTG7SBrIasidV5SyxX0EpBqYJA5zUvs8JwVE6aDC06HZpbw=s176-c-k-c0x00ffffff-no-rj-mo",
        "Atif Aslam" to "https://yt3.ggpht.com/ytc/AIdro_nQsILRulM0zhPqWpifhmOIK8mAzHczKRAssr6g3NVjWO8=s176-c-k-c0x00ffffff-no-rj-mo",
        "Badshah" to "https://yt3.ggpht.com/-9oGvXUOGtVCmGynMpDFsgufXGL_IRKYxjF3bff8_qnIazQDrIa2MXDT5-xAKAA6rIEC8x2EfiM=s176-c-k-c0x00ffffff-no-rj-mo",
        "Billie Eilish" to "https://yt3.ggpht.com/dirvtoDAmx-u0UR76-pxfhYL6Wxj2vfL2geUcxDwk62tTWWhGG6QDGc63RG3NdOz38-yBwRHDQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Coldplay" to "https://yt3.ggpht.com/vWWn3HO1emNl2iGb08UuY4q_OtqXwUUWJMjMDr6bBPpuCBoWg-dE_Gu-yoMQNrBqb2gMzA3wLQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Ed Sheeran" to "https://yt3.ggpht.com/pZQ5JMD4EOI8TcNYAPTzMexe_fC0CKnb_hYlV4rPfIzmDidF239fH1XKmzkeT30XSg7fxNwc_w=s176-c-k-c0x00ffffff-no-rj-mo",
        "Eminem" to "https://yt3.ggpht.com/8yd6Ce-sUyDjr4SbcpSrFGHK7lgDIzT24_uAet_h5A7SkKIotSzeSyseAuwuHBsjKpdDR9RIm-s=s176-c-k-c0x00ffffff-no-rj-mo",
        "Guru Randhawa" to "https://yt3.ggpht.com/djplSJ25P6NAn2Tzvbi-nnUwJdnLtwqReZK5I0Vk3q72oM9nGnkWzTB9TLVfVRa7W1_iju0YQ0E=s176-c-k-c0x00ffffff-no-rj-mo",
        "Hasan Raheem" to "https://yt3.ggpht.com/y0NiIYHQT4--SM3Jm2SMI3BJ7HYtqxWioQTkr-6qLGiAymI_tVNQBPfvqqlayaw-A76Lz-UeRA=s176-c-k-c0x00ffffff-no-rj-mo",
        "Imagine Dragons" to "https://yt3.ggpht.com/xFLI_PtUuARlBqLlA2oTFVd7v7VYOQQjATl9_Ycyg3u0qgJJriEIZXBVWrjQSMs91xBOjuTt0A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Jagjit Singh" to "https://yt3.ggpht.com/W9DXJCU329a4igToWp8zXaxVklk9aBkzZFX_0655K5HSv39bFZd-EGCOrWkj7DYqDHEfVnp3-A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Jubin Nautiyal" to "https://yt3.ggpht.com/H2Ml5UObbCePh2hgUmfLLV3d7NoNO6pqgloMKOMD30sGvOSyBGzeZoNBm_hOwzAzGMHn2Lpn=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kendrick Lamar" to "https://yt3.ggpht.com/j1szYhuen1uT1D1icpjxHMFyBc0xINWK1eMtSzrB0TL5jliB7t3JB_wJ6UA9twV7VelxpKEc=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kishore Kumar" to "https://yt3.ggpht.com/qX1lRvd77fQ90L98REGbcImKiBlBO6Rvec-z8KNY73AA75u6G1dW4T3njLVOqoeF4uv6ZVIY=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kumar Sanu" to "https://yt3.ggpht.com/nc-G3NVJihCnMOuDmYI8JEUGdpVy1gHA5nfkvXAXWxlgo3mHDNWpPN2ZDCItBNVBXtST3DkF2w=s176-c-k-c0x00ffffff-no-rj-mo",
        "Lata Mangeshkar" to "https://yt3.ggpht.com/t1KBLb88VhoCXsnq8QYhpwmD41tcdvnKxq9injUT-kvGUnmfipJScsyo_EjATWHSEexZraZnHzE=s176-c-k-c0x00ffffff-no-rj-mo",
        "Linkin Park" to "https://yt3.ggpht.com/OtUf050j6w6iRPUmGgmzblD2saluxUusxiVmo0-SMUnWiNKwR89JL_-xJ6JvIEram8UbPT_zDA=s176-c-k-c0x00ffffff-no-rj-mo",
        "Mohammed Rafi" to "https://yt3.googleusercontent.com/ytc/AIdro_l9DAoLVqYJ_RyEmKQjiK1jN8IOMwvsMZ60_jmD3BzG8A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Nusrat Fateh Ali Khan" to "https://yt3.googleusercontent.com/ytc/AIdro_lA7l8--l760xhfABzhdkEAAl3p7Y_OZqT2kUQA7CPGbw=s176-c-k-c0x00ffffff-no-rj-mo",
        "Prateek Kuhad" to "https://yt3.ggpht.com/BiRpK2glMND5F33a5ZwrwU8XSFnV2Ec36pl_3ygI73Dz1oqPZ-_M8f-drqAIP3rIUgLEx7t1aQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Pritam" to "https://yt3.ggpht.com/ytc/AIdro_kJvcUF9pzVo0EwhVjoXw6OoFKjcDa3nPpwzMGoTZ4998M=s176-c-k-c0x00ffffff-no-rj-mo",
        "Shreya Ghoshal" to "https://yt3.ggpht.com/PgINZNe0qVxgMSXKG5vF82bNN4WCC12zgWsz9I7OLs4CLF9Cn0Vxq7Xc1ToupnzXrCv0nKfe3VM=s176-c-k-c0x00ffffff-no-rj-mo",
        "Taylor Swift" to "https://yt3.ggpht.com/5cW4-NDteLLBaWpsjSirr7EmaOKtFGyX8PG2-6Xx7RELneLZe50Y5Bv9oEothnH9BOqxUpClfA=s176-c-k-c0x00ffffff-no-rj-mo",
        "The Weeknd" to "https://yt3.ggpht.com/WHvw1ak1FcJaHeEiTmG2iN0dqEjjPxAtT_tA8ruJ3MlNr9I-RHsAur1iAenYeQN_d6LNPH2Z8Ic=s176-c-k-c0x00ffffff-no-rj-mo",
        "Travis Scott" to "https://yt3.ggpht.com/ytc/AIdro_lYT_V7ztsYEvILayV7Ey_fgzx2VYpeLJxFXf1TO0rjPH8=s176-c-k-c0x00ffffff-no-rj-mo",
        "Young Stunners" to "https://yt3.ggpht.com/zGaJjNDJcPtVAS_1iwOT-Ka4HH8U2eRkZld2d8FNxwvfMePFRSjew-Qi3H4JbkHTaHliAAEQPQ=s176-c-k-c0x00ffffff-no-rj-mo",
    ).mapKeys { it.key.key() }

    /** First the best known of every group, taking turns between the languages. */
    fun start(languages: List<String>, count: Int = 15): List<String> {
        val chosen = languages.ifEmpty { listOf("Hindi", "English", "Punjabi") }.mapNotNull { groups[it] }
        val result = linkedSetOf<String>()
        for (place in 0 until 6) for (group in 0 until 7) for (language in chosen) {
            language.getOrNull(group)?.getOrNull(place)?.let(result::add)
        }
        return result.take(count)
    }

    fun similar(artist: String, shown: List<String>, count: Int = 2): List<String> {
        val key = artist.key()
        val group = languages.firstNotNullOfOrNull { (name, _) -> groups[name]?.firstOrNull { group -> group.any { it.key() == key } } }.orEmpty()
        return group.filter { name -> name.key() != key && shown.none { it.key() == name.key() } }.take(count)
    }

    fun matching(text: String): List<String> =
        languages.flatMap { groups[it.first].orEmpty().flatten() }.distinct().filter { text.key() in it.key() }
}
