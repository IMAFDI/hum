import Foundation

/// Artists to offer in the setup, by language. Those in one group sound alike, so picking one brings up the others.
/// ponytail: a hand-made list. YouTube has no "similar artists", and guessing from its mixes gives film names and labels.
enum ArtistGuide {
    static let languages: [(name: String, native: String)] = [
        ("Hindi", "हिन्दी"), ("Punjabi", "ਪੰਜਾਬੀ"), ("English", "English"), ("Urdu", "اردو"),
        ("Tamil", "தமிழ்"), ("Telugu", "తెలుగు"), ("Bengali", "বাংলা"), ("Marathi", "मराठी"),
    ]

    static let groups: [String: [[String]]] = [
        "Hindi": [["Arijit Singh", "Atif Aslam", "Jubin Nautiyal", "Armaan Malik", "Darshan Raval", "Vishal Mishra"],
                  ["Shreya Ghoshal", "Sunidhi Chauhan", "Neha Kakkar", "Jonita Gandhi"],
                  ["Pritam", "A. R. Rahman", "Mohit Chauhan", "KK"],
                  ["Anuv Jain", "Prateek Kuhad", "Aditya Rikhari", "The Local Train"],
                  ["Badshah", "Yo Yo Honey Singh", "Raftaar", "Divine"],
                  ["Kishore Kumar", "Lata Mangeshkar", "Mohammed Rafi", "Asha Bhosle"],
                  ["Kumar Sanu", "Udit Narayan", "Alka Yagnik", "Sonu Nigam"]],
        "Punjabi": [["Diljit Dosanjh", "Karan Aujla", "AP Dhillon", "Shubh", "Sidhu Moose Wala"],
                    ["Guru Randhawa", "Jass Manak", "Harrdy Sandhu", "B Praak"],
                    ["Satinder Sartaaj", "Amrinder Gill", "Gurdas Maan"]],
        "English": [["Taylor Swift", "Ed Sheeran", "Adele", "Olivia Rodrigo"], ["The Weeknd", "Drake", "Bruno Mars", "Post Malone"],
                    ["Coldplay", "Imagine Dragons", "Arctic Monkeys", "Linkin Park"], ["Billie Eilish", "Dua Lipa", "Lana Del Rey", "Ariana Grande"],
                    ["Eminem", "Kendrick Lamar", "Travis Scott"]],
        "Urdu": [["Ali Sethi", "Hasan Raheem", "Asim Azhar", "Young Stunners"], ["Nusrat Fateh Ali Khan", "Rahat Fateh Ali Khan", "Abida Parveen"],
                 ["Jagjit Singh", "Mehdi Hassan", "Ghulam Ali"]],
        "Tamil": [["Anirudh Ravichander", "Yuvan Shankar Raja", "Harris Jayaraj", "Santhosh Narayanan"], ["Sid Sriram", "Pradeep Kumar", "Chinmayi"],
                  ["Ilaiyaraaja", "S. P. Balasubrahmanyam", "K. J. Yesudas"]],
        "Telugu": [["Devi Sri Prasad", "Thaman S", "Anirudh Ravichander"], ["Sid Sriram", "Anurag Kulkarni", "Chinmayi"], ["S. P. Balasubrahmanyam", "K. S. Chithra"]],
        "Bengali": [["Anupam Roy", "Rupam Islam", "Arijit Singh"], ["Fossils", "Chandrabindoo", "Cactus"], ["Hemanta Mukherjee", "Manna Dey"]],
        "Marathi": [["Ajay-Atul", "Avadhoot Gupte", "Shreya Ghoshal"], ["Suresh Wadkar", "Lata Mangeshkar"]],
    ]

    /// Channel pictures looked up beforehand, so that opening the setup doesn't send YouTube dozens of requests.
    /// Others are looked up when first shown.
    static let photos = Dictionary(uniqueKeysWithValues: [
        "Ali Sethi": "https://yt3.ggpht.com/Pkk2qRV5e-TvdaGAyEEpQHu7ZEbX5tVoaGB7ymuir71PPgUPV4cx-hg0XoNKP45w-5_eeQQghg=s176-c-k-c0x00ffffff-no-rj-mo",
        "Anuv Jain": "https://yt3.ggpht.com/jD_fMyavCIO4L4N8PYYTBmR5_BbZmczV5dzOjvuWH4z3XQ1kjJm5HAhyEmQk2xD90dlPUo1DX7o=s176-c-k-c0x00ffffff-no-rj-mo",
        "Arctic Monkeys": "https://yt3.ggpht.com/LwqWjGUFrrBLB45N0FdHOuOqY0i223YqVds0tkQkk8dSJccj0L2uWJjbx1kxOJY47eUqP0Gx=s176-c-k-c0x00ffffff-no-rj-mo",
        "Asim Azhar": "https://yt3.ggpht.com/ElAl2GDXRcHmXa2pFSMQ6L2et1EjTG7SBrIasidV5SyxX0EpBqYJA5zUvs8JwVE6aDC06HZpbw=s176-c-k-c0x00ffffff-no-rj-mo",
        "Atif Aslam": "https://yt3.ggpht.com/ytc/AIdro_nQsILRulM0zhPqWpifhmOIK8mAzHczKRAssr6g3NVjWO8=s176-c-k-c0x00ffffff-no-rj-mo",
        "Badshah": "https://yt3.ggpht.com/-9oGvXUOGtVCmGynMpDFsgufXGL_IRKYxjF3bff8_qnIazQDrIa2MXDT5-xAKAA6rIEC8x2EfiM=s176-c-k-c0x00ffffff-no-rj-mo",
        "Billie Eilish": "https://yt3.ggpht.com/dirvtoDAmx-u0UR76-pxfhYL6Wxj2vfL2geUcxDwk62tTWWhGG6QDGc63RG3NdOz38-yBwRHDQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Coldplay": "https://yt3.ggpht.com/vWWn3HO1emNl2iGb08UuY4q_OtqXwUUWJMjMDr6bBPpuCBoWg-dE_Gu-yoMQNrBqb2gMzA3wLQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Ed Sheeran": "https://yt3.ggpht.com/pZQ5JMD4EOI8TcNYAPTzMexe_fC0CKnb_hYlV4rPfIzmDidF239fH1XKmzkeT30XSg7fxNwc_w=s176-c-k-c0x00ffffff-no-rj-mo",
        "Eminem": "https://yt3.ggpht.com/8yd6Ce-sUyDjr4SbcpSrFGHK7lgDIzT24_uAet_h5A7SkKIotSzeSyseAuwuHBsjKpdDR9RIm-s=s176-c-k-c0x00ffffff-no-rj-mo",
        "Guru Randhawa": "https://yt3.ggpht.com/djplSJ25P6NAn2Tzvbi-nnUwJdnLtwqReZK5I0Vk3q72oM9nGnkWzTB9TLVfVRa7W1_iju0YQ0E=s176-c-k-c0x00ffffff-no-rj-mo",
        "Hasan Raheem": "https://yt3.ggpht.com/y0NiIYHQT4--SM3Jm2SMI3BJ7HYtqxWioQTkr-6qLGiAymI_tVNQBPfvqqlayaw-A76Lz-UeRA=s176-c-k-c0x00ffffff-no-rj-mo",
        "Imagine Dragons": "https://yt3.ggpht.com/xFLI_PtUuARlBqLlA2oTFVd7v7VYOQQjATl9_Ycyg3u0qgJJriEIZXBVWrjQSMs91xBOjuTt0A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Jagjit Singh": "https://yt3.ggpht.com/W9DXJCU329a4igToWp8zXaxVklk9aBkzZFX_0655K5HSv39bFZd-EGCOrWkj7DYqDHEfVnp3-A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Jubin Nautiyal": "https://yt3.ggpht.com/H2Ml5UObbCePh2hgUmfLLV3d7NoNO6pqgloMKOMD30sGvOSyBGzeZoNBm_hOwzAzGMHn2Lpn=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kendrick Lamar": "https://yt3.ggpht.com/j1szYhuen1uT1D1icpjxHMFyBc0xINWK1eMtSzrB0TL5jliB7t3JB_wJ6UA9twV7VelxpKEc=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kishore Kumar": "https://yt3.ggpht.com/qX1lRvd77fQ90L98REGbcImKiBlBO6Rvec-z8KNY73AA75u6G1dW4T3njLVOqoeF4uv6ZVIY=s176-c-k-c0x00ffffff-no-rj-mo",
        "Kumar Sanu": "https://yt3.ggpht.com/nc-G3NVJihCnMOuDmYI8JEUGdpVy1gHA5nfkvXAXWxlgo3mHDNWpPN2ZDCItBNVBXtST3DkF2w=s176-c-k-c0x00ffffff-no-rj-mo",
        "Lata Mangeshkar": "https://yt3.ggpht.com/t1KBLb88VhoCXsnq8QYhpwmD41tcdvnKxq9injUT-kvGUnmfipJScsyo_EjATWHSEexZraZnHzE=s176-c-k-c0x00ffffff-no-rj-mo",
        "Linkin Park": "https://yt3.ggpht.com/OtUf050j6w6iRPUmGgmzblD2saluxUusxiVmo0-SMUnWiNKwR89JL_-xJ6JvIEram8UbPT_zDA=s176-c-k-c0x00ffffff-no-rj-mo",
        "Mohammed Rafi": "https://yt3.googleusercontent.com/ytc/AIdro_l9DAoLVqYJ_RyEmKQjiK1jN8IOMwvsMZ60_jmD3BzG8A=s176-c-k-c0x00ffffff-no-rj-mo",
        "Nusrat Fateh Ali Khan": "https://yt3.googleusercontent.com/ytc/AIdro_lA7l8--l760xhfABzhdkEAAl3p7Y_OZqT2kUQA7CPGbw=s176-c-k-c0x00ffffff-no-rj-mo",
        "Prateek Kuhad": "https://yt3.ggpht.com/BiRpK2glMND5F33a5ZwrwU8XSFnV2Ec36pl_3ygI73Dz1oqPZ-_M8f-drqAIP3rIUgLEx7t1aQ=s176-c-k-c0x00ffffff-no-rj-mo",
        "Pritam": "https://yt3.ggpht.com/ytc/AIdro_kJvcUF9pzVo0EwhVjoXw6OoFKjcDa3nPpwzMGoTZ4998M=s176-c-k-c0x00ffffff-no-rj-mo",
        "Shreya Ghoshal": "https://yt3.ggpht.com/PgINZNe0qVxgMSXKG5vF82bNN4WCC12zgWsz9I7OLs4CLF9Cn0Vxq7Xc1ToupnzXrCv0nKfe3VM=s176-c-k-c0x00ffffff-no-rj-mo",
        "Taylor Swift": "https://yt3.ggpht.com/5cW4-NDteLLBaWpsjSirr7EmaOKtFGyX8PG2-6Xx7RELneLZe50Y5Bv9oEothnH9BOqxUpClfA=s176-c-k-c0x00ffffff-no-rj-mo",
        "The Weeknd": "https://yt3.ggpht.com/WHvw1ak1FcJaHeEiTmG2iN0dqEjjPxAtT_tA8ruJ3MlNr9I-RHsAur1iAenYeQN_d6LNPH2Z8Ic=s176-c-k-c0x00ffffff-no-rj-mo",
        "Travis Scott": "https://yt3.ggpht.com/ytc/AIdro_lYT_V7ztsYEvILayV7Ey_fgzx2VYpeLJxFXf1TO0rjPH8=s176-c-k-c0x00ffffff-no-rj-mo",
        "Young Stunners": "https://yt3.ggpht.com/zGaJjNDJcPtVAS_1iwOT-Ka4HH8U2eRkZld2d8FNxwvfMePFRSjew-Qi3H4JbkHTaHliAAEQPQ=s176-c-k-c0x00ffffff-no-rj-mo",
    ].map { (Taste.key($0.key), $0.value) })

    /// First the best known of every group, taking turns between the languages.
    static func start(for languages: [String], count: Int = 15) -> [String] {
        let chosen = (languages.isEmpty ? ["Hindi", "English", "Punjabi"] : languages).compactMap { groups[$0] }
        var result: [String] = []
        for place in 0..<6 {
            for group in 0..<7 {
                for language in chosen where language.indices.contains(group) && language[group].indices.contains(place) {
                    if !result.contains(language[group][place]) { result.append(language[group][place]) }
                }
            }
        }
        return Array(result.prefix(count))
    }

    static func similar(to artist: String, excluding shown: [String], count: Int = 2) -> [String] {
        let key = Taste.key(artist), group = languages.lazy.compactMap { groups[$0.name]?.first { $0.contains { Taste.key($0) == key } } }.first ?? []
        return Array(group.filter { name in Taste.key(name) != key && !shown.contains { Taste.key($0) == Taste.key(name) } }.prefix(count))
    }

    static func matching(_ text: String) -> [String] {
        var seen: Set<String> = []
        return languages.flatMap { groups[$0.name] ?? [] }.joined().filter { Taste.key($0).contains(Taste.key(text)) && seen.insert($0).inserted }
    }
}
