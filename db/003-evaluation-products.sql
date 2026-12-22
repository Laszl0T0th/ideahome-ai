CREATE TABLE rag_evaluation_products (
    image_url VARCHAR(255) PRIMARY KEY,
    label VARCHAR(255) UNIQUE NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO rag_evaluation_products (image_url, label) VALUES
('/images/philips-lampe.png', 'Philips Hue Smart Lamp'),
('/images/nestThermostat.png', 'Nest Learning Thermostat'),
('/images/ecobee-premium-smart-thermostat.jpg', 'Ecobee Smart Thermostat'),
('/images/amazonAlexa.jpg', 'Amazon Echo (Alexa)'),
('/images/googleNest.jpg', 'Google Nest Hub'),
('/images/lifxLampe.jpg', 'LIFX Smart Lamp'),
('/images/ringVideo.jpg', 'Ring Video Doorbell Pro'),
('/images/smartThingsHub.jpg', 'SmartThings Hub'),
('/images/wyzeCam.jpg', 'Wyze Cam'),
('/images/roborockSaugroboter.jpg', 'Roborock S7'),
('/images/sonosOneSmartLautsprecher.jpg', 'Sonos One'),
('/images/nvidiaShieldTV.jpg', 'Nvidia Shield TV'),
('/images/philipsSmartSleep.jpg', 'Philips SmartSleep'),
('/images/garminVenu.jpg', 'Garmin Venu 2'),
('/images/ouraRing.png', 'Oura Ring');
