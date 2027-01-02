package app.withfam.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val languages = listOf("English","ಕನ್ನಡ","हिन्दी","தமிழ்","తెలుగు")
private val translations = """
Practice|ಅಭ್ಯಾಸ|अभ्यास|பயிற்சி|సాధన
Open SOS|SOS ತೆರೆಯಿರಿ|SOS खोलें|SOS திற|SOS తెరవండి
Circle SOS|ಗುಂಪಿಗೆ SOS|समूह को SOS|குழு SOS|సమూహానికి SOS
Roadside actions|ರಸ್ತೆ ಸಹಾಯ|सड़क पर सहायता|சாலை உதவி|రోడ్డు సహాయం
Nearby services|ಹತ್ತಿರದ ಸೇವೆಗಳು|आसपास की सेवाएँ|அருகிலுள்ள சேவைகள்|సమీప సేవలు
Share spot|ಸ್ಥಳ ಹಂಚಿ|जगह साझा करें|இடத்தைப் பகிர்|ప్రదేశం పంచుకోండి
Highway tow|ಹೆದ್ದಾರಿ ನೆರವು|हाईवे सहायता|நெடுஞ்சாலை உதவி|హైవే సహాయం
Rides|ಪ್ರಯಾಣಗಳು|यात्राएँ|பயணங்கள்|ప్రయాణాలు
Total km|ಒಟ್ಟು ಕಿ.ಮೀ.|कुल किमी|மொத்த கி.மீ.|మొత్తం కి.మీ.
Today|ಇಂದು|आज|இன்று|ఈరోజు
Edit profile|ಪ್ರೊಫೈಲ್ ಸಂಪಾದಿಸಿ|प्रोफ़ाइल बदलें|சுயவிவரத்தைத் திருத்து|ప్రొఫైల్ సవరించండి
Personal details|ವೈಯಕ್ತಿಕ ವಿವರಗಳು|व्यक्तिगत जानकारी|தனிப்பட்ட விவரங்கள்|వ్యక్తిగత వివరాలు
Edit personal details|ವಿವರಗಳನ್ನು ಬದಲಿಸಿ|जानकारी बदलें|விவரங்களைத் திருத்து|వివరాలు మార్చండి
Appearance|ವಿನ್ಯಾಸ|दिखावट|தோற்றம்|రూపం
Mobile number|ಮೊಬೈಲ್ ಸಂಖ್ಯೆ|मोबाइल नंबर|கைபேசி எண்|మొబైల్ నంబర్
Sign out?|ಹೊರಬರುವಿರಾ?|साइन आउट करें?|வெளியேறவா?|సైన్ అవుట్ చేయాలా?
Signing out stops location sharing from this phone. Your circle and saved places will stay in your account.|ಹೊರಬಂದರೆ ಈ ಫೋನಿನಿಂದ ಸ್ಥಳ ಹಂಚಿಕೆ ನಿಲ್ಲುತ್ತದೆ. ಗುಂಪು ಮತ್ತು ಉಳಿಸಿದ ಸ್ಥಳಗಳು ಖಾತೆಯಲ್ಲಿರುತ್ತವೆ.|साइन आउट करने पर इस फ़ोन से लोकेशन साझा करना बंद होगा। समूह और सेव की गई जगहें खाते में रहेंगी।|வெளியேறினால் இந்த ஃபோனிலிருந்து இருப்பிடப் பகிர்வு நிற்கும். குழுவும் சேமித்த இடங்களும் கணக்கில் இருக்கும்.|సైన్ అవుట్ చేస్తే ఈ ఫోన్ నుండి లొకేషన్ షేరింగ్ ఆగుతుంది. సమూహం, సేవ్ చేసిన ప్రదేశాలు ఖాతాలో ఉంటాయి.
Send routine updates less often and load routes on request. SOS stays available.|ಸಾಮಾನ್ಯ ನವೀಕರಣಗಳು ಕಡಿಮೆಯಾಗುತ್ತವೆ. ಕೇಳಿದಾಗ ಮಾರ್ಗ ತೋರಿಸಲಾಗುತ್ತದೆ. SOS ಲಭ್ಯವಿರುತ್ತದೆ.|सामान्य अपडेट कम बार भेजें और ज़रूरत पर रास्ता देखें। SOS उपलब्ध रहेगा।|வழக்கமான புதுப்பிப்புகள் குறையும். கேட்கும்போது பாதை காட்டப்படும். SOS கிடைக்கும்.|సాధారణ అప్‌డేట్‌లు తగ్గుతాయి. అడిగినప్పుడు మార్గం చూపిస్తాము. SOS అందుబాటులో ఉంటుంది.
Automatic arrival checks|ಸ್ವಯಂಚಾಲಿತ ಆಗಮನ ಪರಿಶೀಲನೆ|पहुँचने की अपने आप जाँच|தானியங்கி வருகைச் சரிபார்ப்பு|ఆటోమేటిక్ రాక తనిఖీలు
On familiar trips, notify my circle if I miss my usual arrival window.|ಪರಿಚಿತ ಪ್ರಯಾಣದಲ್ಲಿ ಎಂದಿನ ಸಮಯಕ್ಕೆ ತಲುಪದಿದ್ದರೆ ನನ್ನ ಗುಂಪಿಗೆ ತಿಳಿಸಿ.|नियमित सफ़र में समय पर न पहुँचने पर मेरे समूह को बताएँ।|வழக்கமான பயணங்களில் நேரத்துக்கு வரவில்லை என்றால் குழுவுக்குத் தெரிவிக்கவும்.|తరచూ వెళ్లే దారిలో సమయానికి చేరకపోతే నా సమూహానికి తెలియజేయండి.
Set a one-time check|ಒಮ್ಮೆ ಪರಿಶೀಲಿಸಿ|एक बार की जाँच सेट करें|ஒருமுறை சரிபார்க்க அமைக்கவும்|ఒక్కసారి తనిఖీ చేయండి
Map|ನಕ್ಷೆ|नक्शा|வரைபடம்|మ్యాప్
Driving|ಪ್ರಯಾಣ|सफ़र|பயணம்|ప్రయాణం
Safety|ಸುರಕ್ಷತೆ|सुरक्षा|பாதுகாப்பு|భద్రత
Family|ಕುಟುಂಬ|परिवार|குடும்பம்|కుటుంబం
Settings|ಸೆಟ್ಟಿಂಗ್‌ಗಳು|सेटिंग्स|அமைப்புகள்|సెట్టింగ్‌లు
Preferences|ಆದ್ಯತೆಗಳು|प्राथमिकताएँ|விருப்பங்கள்|ప్రాధాన్యతలు
Language|ಭಾಷೆ|भाषा|மொழி|భాష
Your circle|ನಿಮ್ಮ ಗುಂಪು|आपका समूह|உங்கள் குழு|మీ సమూహం
This phone|ಈ ಫೋನ್|यह फ़ोन|இந்த ஃபோன்|ఈ ఫోన్
Saved places|ಉಳಿಸಿದ ಸ್ಥಳಗಳು|सहेजी गई जगहें|சேமித்த இடங்கள்|సేవ్ చేసిన ప్రదేశాలు
Crash detection|ಅಪಘಾತ ಪತ್ತೆ|दुर्घटना की पहचान|விபத்தைக் கண்டறிதல்|ప్రమాద గుర్తింపు
Emergency contacts|ತುರ್ತು ಸಂಪರ್ಕಗಳು|आपातकालीन संपर्क|அவசரத் தொடர்புகள்|అత్యవసర పరిచయాలు
Notifications|ಸೂಚನೆಗಳು|सूचनाएँ|அறிவிப்புகள்|నోటిఫికేషన్లు
App permissions|ಅನುಮತಿಗಳು|ऐप की अनुमतियाँ|அனுமதிகள்|అనుమతులు
Sign out|ಹೊರಬನ್ನಿ|साइन आउट|வெளியேறு|సైన్ అవుట్
Low data usage|ಕಡಿಮೆ ಡೇಟಾ ಬಳಕೆ|कम डेटा इस्तेमाल करें|தரவு சேமிப்பு|డేటా ఆదా
Arrival check|ತಲುಪಿದ ಪರಿಶೀಲನೆ|पहुँचने की पुष्टि|வருகை உறுதி|చేరుకున్నట్లు నిర్ధారణ
Add a saved place first|ಮೊದಲು ಸ್ಥಳ ಉಳಿಸಿ|पहले जगह सहेजें|முதலில் இடத்தைச் சேமிக்கவும்|ముందుగా ప్రదేశాన్ని సేవ్ చేయండి
Choose a place|ಸ್ಥಳ ಆರಿಸಿ|जगह चुनें|இடத்தைத் தேர்ந்தெடுக்கவும்|ప్రదేశాన్ని ఎంచుకోండి
Two-wheeler|ದ್ವಿಚಕ್ರ ವಾಹನ|दो पहिया|இருசக்கரம்|ద్విచక్ర వాహనం
Night ride|ರಾತ್ರಿ ಪ್ರಯಾಣ|रात का सफ़र|இரவுப் பயணம்|రాత్రి ప్రయాణం
Circle alert if unconfirmed|ದೃಢೀಕರಣವಿಲ್ಲದಿದ್ದರೆ ಗುಂಪಿಗೆ ಸೂಚನೆ|पुष्टि न होने पर समूह को सूचना|உறுதி செய்யாவிட்டால் குழுவுக்கு அறிவிப்பு|నిర్ధారణ లేకపోతే సమూహానికి హెచ్చరిక
Confirm manually if location is off|ಸ್ಥಳ ಸೇವೆ ಆಫ್ ಇದ್ದರೆ ಸ್ವತಃ ದೃಢೀಕರಿಸಿ|लोकेशन बंद हो तो खुद पुष्टि करें|இருப்பிடம் முடக்கப்பட்டால் நீங்களே உறுதிசெய்யவும்|లొకేషన్ ఆఫ్ ఉంటే మీరే నిర్ధారించండి
Start check|ಪ್ರಾರಂಭಿಸಿ|शुरू करें|தொடங்கு|ప్రారంభించండి
Arrival unconfirmed|ತಲುಪಿದ್ದು ದೃಢಪಟ್ಟಿಲ್ಲ|पहुँचने की पुष्टि नहीं हुई|வருகை உறுதியாகவில்லை|చేరుకున్నట్లు నిర్ధారణ లేదు
I arrived|ತಲುಪಿದ್ದೇನೆ|पहुँच गया/गई|வந்துவிட்டேன்|చేరుకున్నాను
Cancel|ರದ್ದುಮಾಡಿ|रद्द करें|ரத்துசெய்|రద్దు
Check connection and retry|ಸಂಪರ್ಕ ಪರಿಶೀಲಿಸಿ ಮತ್ತೆ ಪ್ರಯತ್ನಿಸಿ|कनेक्शन जाँचकर फिर कोशिश करें|இணைப்பைச் சரிபார்த்து மீண்டும் முயலவும்|కనెక్షన్ చూసి మళ్లీ ప్రయత్నించండి
Correct a trip|ಪ್ರಯಾಣ ಸರಿಪಡಿಸಿ|सफ़र का साधन सुधारें|பயணத்தைத் திருத்து|ప్రయాణాన్ని సరిచేయండి
Saved on this phone|ಈ ಫೋನಿನಲ್ಲಿ ಉಳಿಸಲಾಗುತ್ತದೆ|इसी फ़ोन में सहेजा जाएगा|இந்த ஃபோனில் சேமிக்கப்படும்|ఈ ఫోన్‌లో సేవ్ అవుతుంది
Motorbike|ಬೈಕ್|मोटरसाइकिल|பைக்|బైక్
Auto|ಆಟೋ|ऑटो|ஆட்டோ|ఆటో
Car|ಕಾರು|कार|கார்|కారు
Bus|ಬಸ್|बस|பேருந்து|బస్సు
Metro or train|ಮೆಟ್ರೋ ಅಥವಾ ರೈಲು|मेट्रो या ट्रेन|மெட்ரோ அல்லது ரயில்|మెట్రో లేదా రైలు
Cycling|ಸೈಕಲ್|साइकिल|மிதிவண்டி|సైకిల్
Walking|ನಡಿಗೆ|पैदल|நடை|నడక
Daily check-in|ದೈನಂದಿನ ಪರಿಶೀಲನೆ|दैनिक चेक-इन|தினசரி சரிபார்ப்பு|రోజువారీ తనిఖీ
Checked in today|ಇಂದು ಪರಿಶೀಲಿಸಲಾಗಿದೆ|आज चेक-इन हो गया|இன்று சரிபார்க்கப்பட்டது|ఈరోజు తనిఖీ పూర్తయింది
Send check-in|ಕ್ಷೇಮ ಸಂದೇಶ ಕಳುಹಿಸಿ|चेक-इन भेजें|நலச் செய்தி அனுப்பு|క్షేమ సందేశం పంపండి
Good morning · I’m OK|ಶುಭೋದಯ · ನಾನು ಚೆನ್ನಾಗಿದ್ದೇನೆ|सुप्रभात · मैं ठीक हूँ|காலை வணக்கம் · நான் நலமாக உள்ளேன்|శుభోదయం · నేను బాగున్నాను
Let your circle know you’re doing well today.|ಇಂದು ನೀವು ಚೆನ್ನಾಗಿದ್ದೀರಿ ಎಂದು ನಿಮ್ಮ ಗುಂಪಿಗೆ ತಿಳಿಸಿ.|अपने समूह को बताएँ कि आप आज ठीक हैं।|இன்று நீங்கள் நலமாக உள்ளீர்கள் என்பதைக் குழுவுக்குத் தெரிவிக்கவும்.|ఈరోజు మీరు బాగున్నారని మీ సమూహానికి తెలియజేయండి.
Privacy & safety|ಗೌಪ್ಯತೆ ಮತ್ತು ಸುರಕ್ಷತೆ|गोपनीयता और सुरक्षा|தனியுரிமை மற்றும் பாதுகாப்பு|గోప్యత మరియు భద్రత
Places only (no live pin)|ಸ್ಥಳಗಳು ಮಾತ್ರ (ಲೈವ್ ಪಿನ್ ಇಲ್ಲ)|केवल स्थान (लाइव पिन नहीं)|இடங்கள் மட்டும் (நேரலை பின் இல்லை)|స్థలాలు మాత్రమే (లైవ్ పిన్ లేదు)
Send saved-place arrivals only without live coordinates.|ಲೈವ್ ಸ್ಥಳವಿಲ್ಲದೆ ಉಳಿಸಿದ ಸ್ಥಳದ ಆಗಮನ ಮಾತ್ರ ಕಳುಹಿಸಿ.|लाइव लोकेशन के बिना केवल सहेजी गई जगह के आगमन भेजें।|நேரலை இருப்பிடம் இல்லாமல் சேமித்த இட வருகை மட்டும் அனுப்பவும்.|లైవ్ లొకేషన్ లేకుండా సేవ్ చేసిన స్థల రాక మాత్రమే పంపండి.
Places only mode active — live pin uploads are paused.|ಸ್ಥಳಗಳು ಮಾತ್ರ ಮೋಡ್ ಚಾಲನೆಯಲ್ಲಿದೆ — ಲೈವ್ ಪಿನ್ ನಿಲ್ಲಿಸಲಾಗಿದೆ.|केवल स्थान मोड चालू है — लाइव पिन रुका हुआ है।|இடங்கள் மட்டும் முறை செயலில் உள்ளது — நேரலை பின் நிறுத்தப்பட்டுள்ளது.|స్థలాలు మాత్రమే మోడ్ ఆన్‌లో ఉంది — లైవ్ పిన్ ఆపబడింది.
Senior daily check-in|ಹಿರಿಯರ ದೈನಂದಿನ ಪರಿಶೀಲನೆ|वरिष्ठ दैनिक चेक-इन|மூத்தோர் தினசரி சரிபார்ப்பு|పెద్దల రోజువారీ తనిఖీ
Show a larger check-in button on Safety.|ಸುರಕ್ಷತೆ ಪುಟದಲ್ಲಿ ದೊಡ್ಡ ‘ನಾನು ಚೆನ್ನಾಗಿದ್ದೇನೆ’ ಬಟನ್ ತೋರಿಸಿ.|सुरक्षा पर बड़ा ‘मैं ठीक हूँ’ बटन दिखाएँ।|பாதுகாப்பில் பெரிய ‘நான் நலம்’ பொத்தானைக் காட்டு.|భద్రతలో పెద్ద ‘నేను బాగున్నాను’ బటన్ చూపించు.
Safety reset|ಸುರಕ್ಷತಾ ಮರುಹೊಂದಿಕೆ|सुरक्षा रीसेट|பாதுகாப்பு மீட்டமைப்பு|భద్రతా రీసెట్
Pause new invites|ಹೊಸ ಆಹ್ವಾನಗಳನ್ನು ನಿಲ್ಲಿಸಿ|नए आमंत्रण रोकें|புதிய அழைப்புகளை நிறுத்து|కొత్త ఆహ్వానాలను ఆపు
Invite family|ಕುಟುಂಬವನ್ನು ಆಹ್ವಾನಿಸಿ|परिवार को आमंत्रित करें|குடும்பத்தை அழை|కుటుంబాన్ని ఆహ్వానించు
Cancel this code|ಈ ಕೋಡ್ ರದ್ದುಮಾಡಿ|यह कोड रद्द करें|இந்தக் குறியீட்டை ரத்துசெய்|ఈ కోడ్ రద్దు చేయి
You look off your usual path — everything OK?|ನೀವು ಎಂದಿನ ದಾರಿಯಿಂದ ಹೊರಗಿದ್ದೀರಿ — ಎಲ್ಲವೂ ಸರಿಯಿದೆಯೇ?|आप सामान्य रास्ते से अलग दिख रहे हैं — सब ठीक है?|வழக்கமான பாதையிலிருந்து விலகியுள்ளீர்கள் — எல்லாம் நலமா?|మీరు సాధారణ దారిలో లేరు — అంతా బాగుందా?
""".trimIndent().lines().associate { val cells=it.split('|'); cells.first() to cells }

private var choice by mutableIntStateOf(-1)

@Composable
internal fun words(key: String): String {
    val context = LocalContext.current
    val index = if (choice >= 0) choice else remember(context) {
        context.getSharedPreferences("language",0).getInt("index",0)
    }
    return translations[key]?.getOrNull(index) ?: key
}

@Composable
internal fun TravelPreferences() {
    val context = LocalContext.current
    val prefs = remember { EncryptedCheckInQueueStore(context.applicationContext).preferences }
    var data by remember { mutableStateOf(prefs.getBoolean("travelDataSaver",false)) }
    var menu by remember { mutableStateOf(false) }
    val currentLangIndex = if (choice < 0) context.getSharedPreferences("language", 0).getInt("index", 0) else choice
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { menu = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(words("Language"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(
            languages.getOrElse(currentLangIndex) { "English" },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
        )
    }
    if (menu) {
        FamModalSheet(
            title = words("Language"),
            onDismissRequest = { menu = false },
        ) {
            Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
                color = app.withfam.mobile.ui.WithFamTheme.colors.cardSurface,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    languages.forEachIndexed { i, language ->
                        if (i > 0) {
                            HorizontalDivider(
                                Modifier.padding(start = 14.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        SheetOptionRow(
                            title = language,
                            selected = i == currentLangIndex,
                            onClick = {
                                choice = i
                                context.getSharedPreferences("language", 0).edit().putInt("index", i).apply()
                                menu = false
                            },
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(Modifier.padding(start=16.dp),color=MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp)) {
            Text(words("Low data usage"),style=MaterialTheme.typography.titleSmall)
            Text(words("Send routine updates less often and load routes on request. SOS stays available."),style=MaterialTheme.typography.bodySmall)
        }
        FamSettingSwitch(data, { data=it; prefs.edit().putBoolean("travelDataSaver",it).apply() })
    }
}
