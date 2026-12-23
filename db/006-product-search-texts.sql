-- Optional search-only text. Apply after loading the demo catalog.
SET NAMES utf8mb4;
CREATE TABLE product_search_texts (
    product_id BIGINT NOT NULL,
    language_code ENUM('en','de','hu') NOT NULL,
    description VARCHAR(1000) NOT NULL,
    search_terms VARCHAR(500) NOT NULL,
    source_hash BINARY(32) NOT NULL,
    PRIMARY KEY (product_id, language_code),
    FOREIGN KEY (product_id) REFERENCES demo_products(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO product_search_texts (product_id,language_code,description,search_terms,source_hash)
SELECT p.id, t.lang, t.body, t.terms, UNHEX(SHA2(JSON_ARRAY(p.name,p.category,p.description),256))
FROM demo_products p
JOIN (
    SELECT '/images/philips-lampe.png', 'en', 'Adjustable lamp with brightness and colour settings for daily routines.', 'dimming, mood lighting, colour control'
    UNION ALL SELECT '/images/philips-lampe.png', 'de', 'Leuchte mit regelbarer Helligkeit und Farbwahl für den Tagesablauf.', 'Dimmen, Stimmungslicht, Lichtfarbe'
    UNION ALL SELECT '/images/philips-lampe.png', 'hu', 'Színes okoslámpa a napi szokásokhoz igazítható fényerővel.', 'hangulatvilágítás, fényerőszabályozás, színváltás'
    UNION ALL SELECT '/images/nestThermostat.png', 'en', 'Learning thermostat that adapts to the household heating schedule to save energy.', 'heating habits, efficient heating'
    UNION ALL SELECT '/images/nestThermostat.png', 'de', 'Selbstlernender Thermostat für sparsames Heizen nach den Gewohnheiten im Haushalt.', 'Heizplan, Energieeinsparung'
    UNION ALL SELECT '/images/nestThermostat.png', 'hu', 'Öntanuló termosztát, amely a fűtési szokásokhoz igazodik az energiatakarékosság érdekében.', 'fűtésprogram, fűtési költségek'
    UNION ALL SELECT '/images/ecobee-premium-smart-thermostat.jpg', 'en', 'Thermostat that uses room temperature readings to improve energy efficiency.', 'indoor sensor, climate control'
    UNION ALL SELECT '/images/ecobee-premium-smart-thermostat.jpg', 'de', 'Thermostat mit Raumtemperaturmessung für eine effiziente Energienutzung.', 'Raumklima, Temperaturfühler'
    UNION ALL SELECT '/images/ecobee-premium-smart-thermostat.jpg', 'hu', 'A helyiség hőmérsékletét mérő termosztát a gazdaságos energiafelhasználáshoz.', 'hőérzékelés, szobahőmérséklet, fűtésszabályozás'
    UNION ALL SELECT '/images/amazonAlexa.jpg', 'en', 'Alexa voice assistant for operating smart home devices.', 'hands-free control, voice commands'
    UNION ALL SELECT '/images/amazonAlexa.jpg', 'de', 'Alexa Sprachassistent zur Bedienung vernetzter Haushaltsgeräte.', 'Sprachsteuerung, Sprachbefehle'
    UNION ALL SELECT '/images/amazonAlexa.jpg', 'hu', 'Alexa hangasszisztens az okosotthon eszközeinek irányításához.', 'hangvezérlés, szóbeli parancsok'
    UNION ALL SELECT '/images/googleNest.jpg', 'en', 'Home hub for monitoring energy use and reviewing recommendations.', 'consumption tracking, energy advice'
    UNION ALL SELECT '/images/googleNest.jpg', 'de', 'Zentrale zur Übersicht des Energieverbrauchs mit Empfehlungen.', 'Verbrauchsanalyse, Stromspartipps'
    UNION ALL SELECT '/images/googleNest.jpg', 'hu', 'Otthoni központ energiafogyasztás követésére és ajánlások megtekintésére.', 'áramfogyasztás, energiatakarékossági tanácsok'
    UNION ALL SELECT '/images/lifxLampe.jpg', 'en', 'Smart lamp with AI-controlled automatic light adjustment.', 'automated illumination, smart bulb'
    UNION ALL SELECT '/images/lifxLampe.jpg', 'de', 'Intelligente Lampe mit automatischer Lichtanpassung durch KI.', 'Beleuchtungsautomatik, Leuchtmittel'
    UNION ALL SELECT '/images/lifxLampe.jpg', 'hu', 'Mesterséges intelligenciával automatikusan alkalmazkodó okosvilágítás.', 'lámpa, önműködő fénybeállítás'
    UNION ALL SELECT '/images/ringVideo.jpg', 'en', 'Video doorbell that detects motion at the entrance and sends alerts.', 'visitor notification, door monitoring'
    UNION ALL SELECT '/images/ringVideo.jpg', 'de', 'Videotürklingel mit Bewegungserkennung und Benachrichtigungen am Hauseingang.', 'Türüberwachung, Besucherhinweis'
    UNION ALL SELECT '/images/ringVideo.jpg', 'hu', 'Videós ajtócsengő mozgásérzékeléssel és értesítéssel a bejáratnál.', 'kapucsengő, látogató, ajtófigyelés'
    UNION ALL SELECT '/images/smartThingsHub.jpg', 'en', 'Central hub for controlling multiple connected smart home devices.', 'home automation, device management'
    UNION ALL SELECT '/images/smartThingsHub.jpg', 'de', 'Steuerzentrale für verschiedene vernetzte Geräte im Smart Home.', 'Hausautomation, Geräteverwaltung'
    UNION ALL SELECT '/images/smartThingsHub.jpg', 'hu', 'Az okosotthon csatlakoztatott készülékeinek központi kezelése.', 'otthonautomatizálás, vezérlőegység'
    UNION ALL SELECT '/images/wyzeCam.jpg', 'en', 'Smart security camera for home surveillance and alarms.', 'property monitoring, camera alerts'
    UNION ALL SELECT '/images/wyzeCam.jpg', 'de', 'Intelligente Überwachungskamera für die Wohnung mit Alarmfunktion.', 'Haussicherheit, Warnmeldungen'
    UNION ALL SELECT '/images/wyzeCam.jpg', 'hu', 'Biztonsági kamera az otthon megfigyelésére és riasztásokra.', 'lakásfelügyelet, kamerás védelem'
    UNION ALL SELECT '/images/roborockSaugroboter.jpg', 'en', 'Robot vacuum that maps rooms for efficient floor cleaning.', 'automated vacuuming, cleaning routes'
    UNION ALL SELECT '/images/roborockSaugroboter.jpg', 'de', 'Saugroboter mit Raumkartierung für effiziente Bodenreinigung.', 'Staubsaugen, Reinigungswege'
    UNION ALL SELECT '/images/roborockSaugroboter.jpg', 'hu', 'Robotporszívó a helyiségek feltérképezéséhez és a padló hatékony tisztításához.', 'automatikus takarítás, porszívózás, útvonaltervezés'
    UNION ALL SELECT '/images/sonosOneSmartLautsprecher.jpg', 'en', 'Smart speaker for controlling music playback by voice.', 'audio, spoken commands'
    UNION ALL SELECT '/images/sonosOneSmartLautsprecher.jpg', 'de', 'Intelligenter Lautsprecher mit Sprachsteuerung für Musik.', 'Audiowiedergabe, Sprachbefehl'
    UNION ALL SELECT '/images/sonosOneSmartLautsprecher.jpg', 'hu', 'Intelligens hangszóró a zenelejátszás hangvezérléséhez.', 'zenehallgatás, lejátszás, hangutasítás'
    UNION ALL SELECT '/images/nvidiaShieldTV.jpg', 'en', 'TV streaming device with AI video enhancement.', 'movie streaming, picture quality'
    UNION ALL SELECT '/images/nvidiaShieldTV.jpg', 'de', 'Streaminggerät für den Fernseher mit KI-Bildoptimierung.', 'Videowiedergabe, Bildqualität'
    UNION ALL SELECT '/images/nvidiaShieldTV.jpg', 'hu', 'Tévéhez készült médialejátszó MI-alapú képjavítással.', 'filmnézés, videóstreamelés, képminőség'
    UNION ALL SELECT '/images/philipsSmartSleep.jpg', 'en', 'Sleep analysis device that uses AI to examine sleep patterns.', 'sleep quality, rest analysis'
    UNION ALL SELECT '/images/philipsSmartSleep.jpg', 'de', 'Gerät zur KI-gestützten Analyse von Schlafmustern.', 'Schlafqualität, nächtliche Erholung'
    UNION ALL SELECT '/images/philipsSmartSleep.jpg', 'hu', 'Az alvási szokásokat mesterséges intelligenciával elemző eszköz.', 'alvásminőség, éjszakai pihenés'
    UNION ALL SELECT '/images/garminVenu.jpg', 'en', 'Fitness tracker for monitoring exercise and reviewing performance.', 'sport, workout progress'
    UNION ALL SELECT '/images/garminVenu.jpg', 'de', 'Fitnesstracker zur Erfassung von Training und sportlicher Leistung.', 'Trainingsanalyse, Aktivitätsmessung'
    UNION ALL SELECT '/images/garminVenu.jpg', 'hu', 'Fitneszkövető a sporttevékenységek mérésére és a teljesítmény értékelésére.', 'edzéselemzés, edzéskövetés, sportteljesítmény'
    UNION ALL SELECT '/images/ouraRing.png', 'en', 'Wearable ring for tracking sleep and everyday activity.', 'movement, activity tracking, rest'
    UNION ALL SELECT '/images/ouraRing.png', 'de', 'Tragbarer Ring zur Erfassung von Schlaf und Alltagsaktivität.', 'Bewegung, Aktivitätsprotokoll, Schlaftracking'
    UNION ALL SELECT '/images/ouraRing.png', 'hu', 'Viselhető okosgyűrű az alvás és a napi aktivitás nyomon követésére.', 'mozgásfigyelés, alváskövetés, gyűrű'
) AS t (image_path,lang,body,terms) ON p.image_url=t.image_path;
