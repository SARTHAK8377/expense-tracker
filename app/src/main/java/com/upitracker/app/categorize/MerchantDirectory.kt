package com.upitracker.app.categorize

/** Known Indian merchants (brand and legal names, as they appear in SMS and UPI IDs). */
object MerchantDirectory {

    val merchants: Map<String, List<String>> = mapOf(
        "Food" to listOf(
            "swiggy", "bundl technologies", "zomato", "eatsure", "dominos", "jubilant foodworks", "pizza hut",
            "kfc", "mcdonalds", "burger king", "subway", "starbucks", "chaayos", "haldiram", "haldirams",
            "barbeque nation", "faasos", "behrouz", "rebel foods", "box8", "wow momo", "theobroma",
            "cafe coffee day", "dunkin", "baskin robbins", "naturals ice cream", "biryani by kilo",
            "third wave coffee", "blue tokai", "magicpin",
            // Zomato's company name since 2025.
            "eternal limited", "bikanervala", "nathus", "sagar ratna", "saravana bhavan", "adyar ananda bhavan", "a2b",
            "mtr foods", "chai point", "tea villa", "chai sutta bar", "keventers", "burger singh", "la pinoz", "lapinoz",
            "mojo pizza", "ovenstory", "taco bell", "wendys", "nandos", "krispy kreme", "pizza express",
            "smoke house deli", "hocco", "kwality walls", "havmor", "cream bell", "mad over donuts",
            "belgian waffle", "wow china", "goli vada pav", "jumboking", "rameshwaram cafe", "paradise biryani",
            "biryani blues", "meghana foods", "tim hortons", "costa coffee", "barista coffee", "sleepy owl",
            "eatfit", "freshmenu", "dineout", "eazydiner", "swiggy dineout",
        ),
        "Groceries" to listOf(
            "blinkit", "grofers", "zepto", "kiranakart", "bigbasket", "supermarket grocery supplies",
            "instamart", "swiggy instamart", "dmart", "avenue supermarts", "jiomart", "reliance fresh",
            "reliance smart", "smart bazaar", "more retail", "spencers", "natures basket", "milkbasket",
            "country delight", "licious", "freshtohome", "star bazaar", "ratnadeep", "amazon fresh",
            "flipkart minutes", "bbnow",
            // Blinkit's company name.
            "blink commerce", "bbdaily", "bb daily", "otipy", "amul dairy", "amul parlour", "mother dairy", "nandini milk",
            "vishal mega mart", "big bazaar", "easyday", "nilgiris", "lulu hypermarket", "metro cash and carry",
            "foodhall", "kirana club",
        ),
        "Shopping" to listOf(
            "amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "tata cliq", "snapdeal", "lenskart",
            "decathlon", "ikea", "croma", "reliance digital", "vijay sales", "firstcry", "pepperfry",
            "urban ladder", "shoppers stop", "lifestyle", "pantaloons", "westside", "zudio", "trends",
            "uniqlo", "purplle", "boat", "mamaearth", "bewakoof", "souled store", "titan company", "tanishq jewellery", "caratlane",
            // Delivery partners: payments to them are cash-on-delivery orders.
            "shadowfax", "delhivery", "ekart", "xpressbees", "ecom express", "dunzo",
            "hennes mauritz", "zara india", "inditex", "max fashion", "max retail", "bata india", "metro shoes",
            "mochi footwear", "puma", "adidas", "nike", "reebok", "skechers", "levis", "allen solly", "van heusen",
            "peter england", "louis philippe", "raymond", "fabindia", "manyavar", "page industries", "nykaa fashion",
            "sugar cosmetics", "lakme", "wow skin", "the man company", "bombay shaving", "bluestone", "candere",
            "kalyan jewellers", "malabar gold", "joyalukkas", "sangeetha mobiles", "poorvika", "samsung", "oneplus",
            "home centre", "wakefit", "sleepwell", "duroflex", "hamleys", "crossword", "paytm mall",
        ),
        "Travel" to listOf(
            "uber", "olacabs", "ola cabs", "ani technologies", "rapido", "roppen", "irctc", "redbus",
            "makemytrip", "goibibo", "cleartrip", "yatra", "ixigo", "indigo", "interglobe", "air india",
            "akasa", "spicejet", "dmrc", "bmrcl", "mmrda", "delhi metro", "namma metro", "mumbai metro",
            "fastag", "nhai", "blusmart", "yulu", "bounce", "zoomcar", "abhibus", "confirmtkt", "parkplus",
            "airbnb", "oyo", "booking com", "agoda",
            "namma yatri", "chalo", "ksrtc", "msrtc", "upsrtc", "tsrtc", "apsrtc", "gsrtc", "rsrtc", "hrtc",
            "best undertaking", "vogo", "easemytrip", "akbar travels", "thomas cook", "treebo", "fabhotels", "zostel",
            "ihcl", "taj hotels", "marriott", "itc hotels", "lemon tree", "ginger hotels", "air india express",
            "vistara", "alliance air", "indian railways", "railyatri", "hyderabad metro", "chennai metro",
            "kochi metro", "pune metro", "lucknow metro", "jaipur metro", "rapid metro", "ncrtc", "namo bharat",
            "toll plaza", "park plus",
        ),
        "Fuel" to listOf(
            "indian oil", "iocl", "bharat petroleum", "bpcl", "hindustan petroleum", "hpcl", "shell",
            "nayara", "jio bp", "reliance bp", "essar oil", "indianoil", "bharat petrol",
        ),
        "Bills & Recharge" to listOf(
            "airtel", "jio", "reliance jio", "vodafone", "vodafone idea", "bsnl", "act fibernet", "hathway",
            "tata play", "tatasky", "dish tv", "d2h", "bescom", "msedcl", "mahadiscom", "tata power",
            "adani electricity", "bses", "torrent power", "tneb", "tangedco", "kseb", "uppcl", "mahanagar gas",
            "indraprastha gas", "igl", "gail gas", "adani gas", "indane", "bharatgas", "hp gas", "billdesk",
            "bbps", "excitel", "you broadband",
            "jio fiber", "airtel xstream", "mtnl", "sun direct", "videocon d2h", "spectra", "railwire", "gtpl",
            "den networks", "jvvnl", "avvnl", "jdvvnl", "pspcl", "dhbvn", "uhbvn", "mppkvvcl", "cesc", "wbsedcl",
            "tsspdcl", "apspdcl", "apepdcl", "bses rajdhani", "bses yamuna", "tpddl", "ndmc", "bwssb",
            "delhi jal board", "hmwssb", "gujarat gas", "torrent gas", "sabarmati gas", "green gas",
        ),
        "Rent" to listOf(
            "nobroker", "nestaway", "stanza living", "zolo", "housing com", "cred rentpay",
            "magicbricks", "99acres", "colive", "rentomojo", "furlenco", "isthara", "settl",
        ),
        "Health" to listOf(
            "apollo", "pharmeasy", "netmeds", "1mg", "tata 1mg", "medplus", "practo", "cultfit", "curefit",
            "healthkart", "wellness forever", "dr lal pathlabs", "thyrocare", "metropolis", "max healthcare",
            "fortis", "manipal hospitals",
            "frank ross", "guardian pharmacy", "davaindia", "jan aushadhi", "pathkind", "redcliffe", "orange health",
            "healthians", "srl diagnostics", "agilus", "aster dm", "narayana health", "medanta", "cloudnine",
            "rainbow hospitals", "lybrate", "mfine", "cult fit", "anytime fitness", "golds gym", "fitpass",
            "specsmakers", "titan eye",
        ),
        "Entertainment" to listOf(
            "netflix", "hotstar", "jiohotstar", "disney", "prime video", "spotify", "youtube", "bookmyshow",
            "pvr", "inox", "cinepolis", "sonyliv", "zee5", "gaana", "wynk", "steam", "playstation", "xbox",
            "dream11", "apple media services", "google play",
            "paytm insider", "jiocinema", "mx player", "hoichoi", "altbalaji", "eros now", "apple services",
            "itunes", "epic games", "riot games", "supercell", "garena", "krafton", "eneba", "g2a", "kinguin",
            "nintendo", "funcity", "smaaash", "timezone", "wonderla", "imagicaa", "kidzania", "pvr inox",
            "carnival cinemas", "miraj cinemas", "movietime", "audible", "pocket fm", "kuku fm", "storytel",
            "jiosaavn", "apple music",
        ),
        "Education" to listOf(
            "byjus", "unacademy", "vedantu", "physics wallah", "physicswallah", "coursera", "udemy", "upgrad",
            "chegg", "scaler", "simplilearn", "great learning",
            "allen career", "aakash educational", "fiitjee", "resonance eduventures", "vidyamandir", "testbook",
            "adda247", "khan academy", "duolingo", "skillshare", "masterclass", "edx", "toppr", "extramarks",
            "cuemath", "whitehat jr", "leap scholar", "leverage edu", "ielts", "british council", "idp education",
            "cbse", "ignou", "nptel",
        ),
        "Investments" to listOf(
            "zerodha", "groww", "nextbillion", "upstox", "angel one", "angelone", "kuvera", "paytm money",
            "smallcase", "indmoney", "mutual fund", "nps trust", "lic", "life insurance corporation",
            "policybazaar", "acko", "go digit",
            "fyers", "5paisa", "icicidirect", "icici securities", "hdfc securities", "kotak securities",
            "motilal oswal", "sharekhan", "etmoney", "et money", "scripbox", "fisdom", "sbi mutual fund",
            "hdfc mutual fund", "axis mutual fund", "nippon india", "mirae asset", "parag parikh", "uti mutual",
            "kfintech", "camsonline", "computer age management", "bse star", "indian clearing corporation", "nsdl",
            "cdsl", "hdfc life", "icici prudential", "sbi life", "max life", "tata aia", "bajaj allianz",
            "star health", "care health", "niva bupa", "hdfc ergo", "icici lombard", "digit insurance",
        ),
    )

    /**
     * Generic words in shop names; checked only after the brand list misses. These also apply to
     * names that read like a person's ("RAJESH TAXI SER"), so no word here should be a common
     * Indian name or surname.
     */
    val keywords: Map<String, List<String>> = mapOf(
        "Food" to listOf(
            "restaurant", "restro", "cafe", "dhaba", "bakery", "bakers", "sweets", "sweet", "kitchen",
            "foods", "food", "biryani", "pizza", "pizzeria", "tea stall", "juice", "canteen", "eatery",
            "caterers", "dosa", "momos", "kulfi", "softy", "ice cream", "icecream", "shake", "shakes", "chaat",
            "rolls", "paratha", "samosa", "thali", "rasoi", "bhojanalaya", "mithai", "halwai", "misthan",
            "mishthan", "burger", "cake", "cakes", "confectionery", "tiffin",
            "tea", "coffee", "snacks", "pastry", "patisserie", "cakery", "bakehouse", "vada pav", "pav bhaji",
            "lassi", "falooda", "chinese", "noodles", "pizza point", "food court", "foodcourt", "mess",
        ),
        "Groceries" to listOf(
            "kirana", "general store", "provision", "provisions", "supermarket", "super market", "mart",
            "dairy", "milk", "vegetables", "vegetable", "fruits", "sabzi", "grocery", "groceries", "departmental store",
        ),
        "Health" to listOf(
            "medical", "medicals", "medicos", "pharmacy", "pharma", "chemist", "chemists", "hospital", "clinic",
            "diagnostics", "diagnostic", "pathology", "pathlabs", "dental", "dentist", "nursing home", "healthcare",
            "optical", "opticals", "opticians", "ayurvedic", "homeopathy", "homoeopathy", "physiotherapy",
            "fitness", "gym", "druggist", "drug house",
        ),
        "Fuel" to listOf("petrol", "petroleum", "fuel", "fuels", "filling station", "service station", "diesel", "cng"),
        "Education" to listOf("school", "college", "university", "academy", "coaching", "tuition", "classes", "institute", "vidyalaya", "principal"),
        "Bills & Recharge" to listOf(
            "electricity", "recharge", "broadband", "postpaid", "prepaid", "power distribution", "water supply", "gas agency",
            "telecom", "cable network", "dth", "gas service", "jal board", "nagar nigam", "municipal corporation",
        ),
        "Entertainment" to listOf("cinema", "cinemas", "multiplex", "gaming", "theatre"),
        // "RFID" is how FASTag toll debits show up ("RFID South Delh").
        "Travel" to listOf(
            "travels", "tours", "cab", "cabs", "taxi", "parking", "toll", "railway", "airlines", "metro", "rfid", "fastag",
            "transport", "tour and travels", "airport", "railways", "bus stand",
        ),
        "Rent" to listOf("rent", "rental", "pg", "hostel", "paying guest", "coliving", "co living"),
        "Shopping" to listOf(
            "garments", "fashion", "footwear", "textiles", "electronics", "mobiles", "store", "stores", "boutique", "jewellers",
            "jewellery", "jewelers", "stationery", "stationers", "book depot", "books", "hardware", "furniture", "watches",
            "cosmetics", "gift", "gifts", "toys", "sanitary", "lifestyle", "apparels", "collections", "saree", "sarees",
        ),
    )

    /** Everyday words people type in payment notes ("chai with friends", "auto to office"). */
    val noteKeywords: Map<String, List<String>> = mapOf(
        "Food" to listOf("lunch", "dinner", "breakfast", "snacks", "coffee", "tea", "chai", "food", "party", "treat", "pizza", "biryani"),
        "Groceries" to listOf("grocery", "groceries", "ration", "vegetables", "sabzi", "milk", "fruits", "kirana"),
        "Travel" to listOf("auto", "cab", "taxi", "bus", "train", "flight", "metro", "ticket", "tickets", "trip", "travel", "toll", "parking"),
        "Fuel" to listOf("petrol", "diesel", "fuel", "cng"),
        "Rent" to listOf("rent", "pg", "maintenance", "deposit"),
        "Health" to listOf("medicine", "medicines", "doctor", "hospital", "tablets", "checkup", "gym"),
        "Entertainment" to listOf("movie", "movies", "game", "games", "concert", "netflix"),
        "Education" to listOf("fees", "fee", "books", "course", "tuition", "exam"),
        "Bills & Recharge" to listOf("recharge", "bill", "wifi", "electricity", "internet", "dth"),
        "Shopping" to listOf("clothes", "shoes", "gift", "shopping"),
        "Personal Transfers" to listOf("loan", "lent", "borrowed", "return", "returned", "split", "share"),
    )
}
