#!/usr/bin/env python3
"""
CurlyPlay Personal EPG Generator (v2.7.0)

Fetches fast public XMLTV feeds in parallel, merges in strict priority order
(preferring feeds that provide programme descriptions), filters strictly to
channels present in channels.json within [now - 12h, now + 48h], preserves
compact <desc> (max 240 chars) and <category> (max 48 chars) with zero DOCTYPE,
and writes a lean gzipped epg.xml.gz (target < 500 KB, hard cap < 1.5 MB).

Standard library only — zero external dependencies required.
"""

from __future__ import annotations

import argparse
import gzip
import io
import json
import os
import re
import ssl
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timedelta, timezone
from xml.sax.saxutils import escape

DEFAULT_FEEDS = [
    # Priority 1: Georgian + CIS + Russian XMLTV feeds (rich <desc> & <category>)
    "https://iptv-epg.org/files/epg-ge.xml.gz",
    "https://www.open-epg.com/files/georgia.xml.gz",
    "https://iptvx.one/epg/epg.xml.gz",
    "https://www.open-epg.com/files/russia.xml.gz",
    "https://iptv-epg.org/files/epg-ru.xml.gz",
    # Priority 2: International FAST & regional XMLTV feeds (movies, docs, sports, music, kids, news)
    "https://epgshare01.online/epgshare01/epg_ripper_PLEX1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_RAKUTEN1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_WHALETVPLUS1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_DISTROTV1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_DELUXEMUSIC1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_UK1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_CA2.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_NL1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_UA1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_AT1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_CH1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_SK1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_ES1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_IN1.xml.gz",
    "https://epgshare01.online/epgshare01/epg_ripper_ZA1.xml.gz",
    "https://www.open-epg.com/files/unitedkingdom.xml.gz",
    "https://iptv-epg.org/files/epg-fr.xml.gz",
    "https://iptv-epg.org/files/epg-de.xml.gz",
]

# Explicit cross-provider alias map (lowercase normalized display name or provider id -> canonical epgId in channels.json)
CURATED_ALIASES = {
    # Georgian channels
    "1tv georgia": "1TV.ge",
    "1tv.ge": "1TV.ge",
    "gpb 1tv": "1TV.ge",
    "first channel georgia": "1TV.ge",
    "პირველი არხი": "1TV.ge",
    "1 არხი": "1TV.ge",
    "2tv.ge": "2TV.ge",
    "gpb 2tv": "2TV.ge",
    "მეორე არხი": "2TV.ge",
    "1tv ganatleba": "2TV.ge",
    "პირველი არხი/ტელესკოლა": "2TV.ge",
    "imedi": "ImediTV.ge",
    "imedi tv": "ImediTV.ge",
    "imedi hd": "ImediTV.ge",
    "იმედი": "ImediTV.ge",
    "ტელეიმედი": "ImediTV.ge",
    "rustavi 2": "Rustavi2.ge",
    "rustavi2": "Rustavi2.ge",
    "რუსთავი 2": "Rustavi2.ge",
    "tv pirveli": "TVPirveli.ge",
    "pirveli tv": "TVPirveli.ge",
    "tv პირველი": "TVPirveli.ge",
    "ტვ პირველი": "TVPirveli.ge",
    "formula": "Formula.ge",
    "formula tv": "Formula.ge",
    "ფორმულა": "Formula.ge",
    "palitra news": "PalitraNews.ge",
    "palitranews": "PalitraNews.ge",
    "პალიტრა news": "PalitraNews.ge",
    "euronews georgia": "EuronewsGeorgia.ge",
    "euronewsgeorgiaen": "EuronewsGeorgia.ge",
    "ევრონიუს საქართველო": "EuronewsGeorgia.ge",
    "bmg": "BMGTV.ge",
    "bmg tv": "BMGTV.ge",
    "ertsulovneba": "Ertsulovneba.ge",
    "ერთსულოვნება": "Ertsulovneba.ge",
    "rioni": "RioniTV.ge",
    "rioni tv": "RioniTV.ge",
    "რიონი": "RioniTV.ge",
    "რიონი tv": "RioniTV.ge",
    "rioni 2": "RioniTV2.ge",
    "rioni tv 2": "RioniTV2.ge",
    "რიონი 2": "RioniTV2.ge",
    "რიონი tv 2": "RioniTV2.ge",
    "gds": "GDSTV.ge",
    "gds tv": "GDSTV.ge",
    "gdstv.ge": "GDSTV.ge",
    "obieqtivi": "ObieqtiviTV.ge",
    "obieqtivi tv": "ObieqtiviTV.ge",
    "ობიექტივი": "ObieqtiviTV.ge",
    "trialeti": "TVTrialeti.ge",
    "trialeti tv": "TVTrialeti.ge",
    "tv trialeti": "TVTrialeti.ge",
    "თრიალეთი": "TVTrialeti.ge",
    "თრიალეთი tv": "TVTrialeti.ge",
    "maestro": "MaestroTV.ge",
    "maestro tv": "MaestroTV.ge",
    "მაესტრო": "MaestroTV.ge",
    "marao": "MaraoTV.ge",
    "marao tv": "MaraoTV.ge",
    "მარაო": "MaraoTV.ge",
    "postv": "PosTV.ge",
    "pos tv": "PosTV.ge",
    "tv 25": "TV25.ge",
    "tv25": "TV25.ge",
    "comedy tv": "ComedyTV.ge",
    "comedy channel": "ComedyTV.ge",
    "კომედი არხი": "ComedyTV.ge",
    "silk universal": "SilkUniversal.ge",
    "silk უნივერსალი": "SilkUniversal.ge",
    "სილქ უნივერსალი": "SilkUniversal.ge",
    "silk.ge": "SilkUniversal.ge",
    "silkუნივერსალი.ge": "SilkUniversal.ge",
    "silk sport 1": "SilkSport1.ge",
    "სილქ სპორტი 1": "SilkSport1.ge",
    "silk sport 2": "SilkSport2.ge",
    "სილქ სპორტი 2": "SilkSport2.ge",
    "silk sport 3": "SilkSport3.ge",
    "სილქ სპორტი 3": "SilkSport3.ge",
    "silk documentary": "SilkDocumentary.ge",
    "silk hollywood movies": "SilkHollywoodMovies.ge",
    "silk movie collection": "SilkMovieCollection.ge",
    "silk kids": "SilkKids.ge",
    "setanta sports 2": "SetantaSports2.ge",
    "setanta sports 2 georgia": "SetantaSports2.ge",
    "setanta sports+ georgia": "SetantaSports2.ge",
    "setanta sports 3": "SetantaSports3.ge",
    # Russian Movies
    "tv1000 action": "vijuTV1000action.ru@SD",
    "viju tv1000 action": "vijuTV1000action.ru@SD",
    "tv1000 русское кино": "vijuTV1000russkoe.ru@SD",
    "viju tv1000 русское": "vijuTV1000russkoe.ru@SD",
    "дом кино": "Domkino.ru@SD",
    "кинохит": "KinoHit.ru@SD",
    "kinohit": "KinoHit.ru@SD",
    "кинопоказ": "Kinopokaz.ru@SD",
    "кинопоказ hd": "Kinopokaz.ru@SD",
    "киносвидание": "Kinosvidanie.ru@SD",
    "kinosvidanie": "Kinosvidanie.ru@SD",
    "наше новое кино": "NasheNovoeKino.ru@SD",
    "nashe novoe kino": "NasheNovoeKino.ru@SD",
    "родное кино": "RodnoeKino.ru@SD",
    "синема": "Cinema.ru@SD",
    "sinema": "Cinema.ru@SD",
    "киномикс": "Kinomix.ru@SD",
    "kinomiks": "Kinomix.ru@SD",
    "киноман": "Kinoman.ru@SD",
    "киноман hd": "Kinoman.ru@SD",
    "тв21": "TV21.ru@SD",
    "тв-21": "TV21.ru@SD",
    "tv21": "TV21.ru@SD",
    "tv XXI": "TV21.ru@SD",
    "тв xxi": "TV21.ru@SD",
    "ретро": "Retro.ru@SD",
    "ретро тв": "Retro.ru@SD",
    ".red": "red.ru@HD",
    "red": "red.ru@HD",
    "red hd": "red.ru@HD",
    ".red hd": "red.ru@HD",
    "star family": "StarFamily.ru@SD",
    "star family hd": "StarFamily.ru@SD",
    "filmuadrama": "FilmUADrama.ua@SD",
    "filmua drama": "FilmUADrama.ua@SD",
    "film.ua drama": "FilmUADrama.ua@SD",
    "дорама": "Dorama.ru@SD",
    "дорама hd": "Dorama.ru@SD",
    "индийское кино": "IndiyskoyeKino.ru@SD",
    "indijskoe kino": "IndiyskoyeKino.ru@SD",
    "bollywood": "Bollywood.ru@HD",
    "bollywood hd": "Bollywood.ru@HD",
    "нтв-хит": "NTVHit.ru@SD",
    "нтв хит": "NTVHit.ru@SD",
    "ntv hit": "NTVHit.ru@SD",
    # Russian Documentary & Knowledge
    "моя планета": "MoyaPlaneta.ru@SD",
    "наука": "Nauka.ru@SD",
    "наука 2.0": "Nauka.ru@SD",
    "история": "Istoriya.ru@SD",
    "живая планета": "ZhivayaPlaneta.ru@SD",
    "живая природа": "ZhivayaPriroda.ru@SD",
    "viju history": "vijuHistory.ru@SD",
    "viju nature": "vijuNature.ru@SD",
    "viju explore": "vijuExplore.ru@SD",
    "viasat history": "vijuHistory.ru@SD",
    "viasat nature": "vijuNature.ru@SD",
    "viasat explore": "vijuExplore.ru@SD",
    "приключения": "Priklyucheniya.ru@SD",
    "приключения hd": "Priklyucheniya.ru@SD",
    "nano": "Nano.ru@HD",
    "nano hd": "Nano.ru@HD",
    "nano tv": "Nano.ru@HD",
    "неизвестная россия": "UnknownRussia.ru@HD",
    "rtg tv": "RTGint.ru@SD",
    "rtg": "RTGint.ru@SD",
    "rtg hd": "RTGint.ru@SD",
    "russian travel guide": "RTGint.ru@SD",
    "большая азия": "BigAsia.ru@SD",
    "арсенал": "Arsenal.ru@SD",
    "глазами туриста": "GlazamiTurista.ru@SD",
    "дикий": "Dikij.ru@SD",
    "дикий hd": "Dikij.ru@SD",
    "охотник и рыболов": "Ohotnikirybolov.ru@SD",
    "охотник и рыболов hd": "Ohotnikirybolov.ru@SD",
    "охота и рыбалка": "Ohotnikirybolov.ru@SD",
    "просвещение": "Prosveshchenie.ru@SD",
    "авто плюс": "AutoPlus.ru@SD",
    "auto plus": "AutoPlus.ru@SD",
    "авто+": "AutoPlus.ru@SD",
    "здоровое тв": "ZdorovoeTV.ru@SD",
    # Russian General & Entertainment
    "тнт": "TNT.ru@SD",
    "тнт hd": "TNT.ru@SD",
    "tnt": "TNT.ru@SD",
    "домашний": "Domashniy.ru@SD",
    "пятница": "Friday.ru@SD",
    "пятница!": "Friday.ru@SD",
    "пятница hd": "Friday.ru@SD",
    "суббота!": "Subbota.ru@SD",
    "суббота": "Subbota.ru@SD",
    "че": "Che.ru@SD",
    "че!": "Che.ru@SD",
    "тв-3": "TV3.ru@SD",
    "тв3": "TV3.ru@SD",
    "тв 3": "TV3.ru@SD",
    "россия к": "RussiaK.ru@HD",
    "россия-к": "RussiaK.ru@HD",
    "россия культура": "RussiaK.ru@HD",
    "россия-культура": "RussiaK.ru@HD",
    "культура": "RussiaK.ru@HD",
    "загородная жизнь": "ZagorodnayaZhizn.ru@SD",
    "мир": "Mir.ru@SD",
    "мир 24": "Mir24.ru@SD",
    "стс": "STS.ru@SD",
    "ctc": "STS.ru@SD",
    "стс love": "STSLove.ru@SD",
    "тнт4": "TNT4.ru@SD",
    "2x2": "2x2.ru@SD",
    "ю": "U.ru@SD",
    "квн тв": "KVNTV.ru@SD",
    "kvn tv": "KVNTV.ru@SD",
    "сарафан": "Sarafan.ru@SD",
    "еда": "Eda.ru@SD",
    "кухня": "Kuhnya.ru@SD",
    "кухня тв": "Kuhnya.ru@SD",
    "kuhnia": "Kuhnya.ru@SD",
    "бобер": "Bober.ru@SD",
    "бобёр": "Bober.ru@SD",
    "драйв": "Drive.ru@SD",
    "точка отрыва": "TochkaOtryva.ru@SD",
    # International News
    "euronews": "EuronewsEnglish.fr",
    "euronews english": "EuronewsEnglish.fr",
    "euronews en": "EuronewsEnglish.fr",
    "france 24": "France24.fr",
    "france 24 english": "France24.fr",
    "france 24 en": "France24.fr",
    "france24 english": "France24.fr",
    "dw": "DW.de",
    "dw english": "DW.de",
    "deutsche welle": "DW.de",
    "deutsche welle english": "DW.de",
    "cnbc": "CNBCUK.uk@SD",
    "cnbc europe": "CNBCUK.uk@SD",
    "cnbc uk": "CNBCUK.uk@SD",
    "livenow from fox": "LiveNOWfromFOX.us@SD",
    "live now from fox": "LiveNOWfromFOX.us@SD",
    "africanews": "AfricanewsEnglish.fr@SD",
    "africanews english": "AfricanewsEnglish.fr@SD",
    "bloomberg": "BloombergTV.us@US",
    "bloomberg tv": "BloombergTV.us@US",
    # International Docs, Movies, Sports, Entertainment, Music, Kids
    "docubox": "DocuBox.nl@SD",
    "bbc earth": "BBCEarth.uk@US",
    "wildearth": "WildEarth.za@SD",
    "wild earth": "WildEarth.za@SD",
    "naturetime": "NatureTime.ca@SD",
    "nature time": "NatureTime.ca@SD",
    "adventure earth": "AdventureEarth.de@SD",
    "inwild": "INWILD.nl@SD",
    "love the planet": "LoveThePlanet.es@EN",
    "waterbear": "WaterBear.ch@SD",
    "autentic history": "AutenticHistory.de@SD",
    "docubay": "DocuBayTV.in@SD",
    "docubay tv": "DocuBayTV.in@SD",
    "outside tv": "OutsideTV.us@SD",
    "outside": "OutsideTV.us@SD",
    "journy": "Journy.us@SD",
    "journy travel": "Journy.us@SD",
    "30a classic movies": "30ATVClassicMovies.us@SD",
    "30a tv classic movies": "30ATVClassicMovies.us@SD",
    "sony movies": "SonyMovies.us@SD",
    "sony movie channel": "SonyMovies.us@SD",
    "dust": "DUST.us@SD",
    "dust sci-fi": "DUST.us@SD",
    "outersphere": "OuterSphere.us@SD",
    "artflix": "ARTFLIXMovieClassics.us@SD",
    "artflix movie classics": "ARTFLIXMovieClassics.us@SD",
    "grjngo": "GrjngoWesternMovies.de@SD",
    "grjngo western movies": "GrjngoWesternMovies.de@SD",
    "nost": "NOST.us@SD",
    "nost classic cinema": "NOST.us@SD",
    "red bull tv": "RedBullTV.at@EUMENA",
    "redbull tv": "RedBullTV.at@EUMENA",
    "fifa+": "FIFAPlusWomen.uk@English",
    "fifa+ women": "FIFAPlusWomen.uk@English",
    "eurovision sport": "EurovisionSport.uk@Europe",
    "fast&funbox": "FastFunBox.nl@SD",
    "fast and fun box": "FastFunBox.nl@SD",
    "fast fun box": "FastFunBox.nl@SD",
    "tennis channel": "TennisChannel.us@SD",
    "trace sport stars": "TraceSportStars.fr@HD",
    "always funny videos": "AlwaysFunnyVideos.us@SD",
    "best of dr. phil": "BestofDrPhil.us@SD",
    "best of dr phil": "BestofDrPhil.us@SD",
    "dr. phil": "BestofDrPhil.us@SD",
    "mystery tv": "MysteryTV.us@UK",
    "pets.tv": "PetsTV.us@SD",
    "pets tv": "PetsTV.us@SD",
    "deluxe dance": "DeluxeDance.de@SD",
    "deluxe dance by kontor": "DeluxeDance.de@SD",
    "deluxe rap": "DeluxeRap.de@SD",
    "clubbing tv": "ClubbingTV.us@UK",
    "lego channel": "LegoChannel.us@SD",
    "lego": "LegoChannel.us@SD",
    "moonbug kids": "MoonbugKids.uk@SD",
    "moonbug": "MoonbugKids.uk@SD",
    "ducktv": "ducktv.sk@HD",
    "ducktv hd": "ducktv.sk@HD",
    "duck tv": "ducktv.sk@HD",
    "smurf tv": "SmurfTV.us@SD",
    "the smurfs": "SmurfTV.us@SD",
    "naruto": "Naruto.us@US",
    # v4.0.1 Expanded English & Russian Aliases
    "bbc news": "BBCNews.uk",
    "bbc world news": "BBCNews.uk",
    "gb news": "GBNews.uk",
    "trt world": "TRTWorld.tr",
    "arirang": "ArirangTV.kr@SD",
    "arirang tv": "ArirangTV.kr@SD",
    "dark matter": "DarkMatterTV.us@SD",
    "dark matter tv": "DarkMatterTV.us@SD",
    "doctor who classic": "DoctorWhoClassic.us@US",
    "classic doctor who": "DoctorWhoClassic.us@US",
    "midnight pulp": "MidnightPulp.us@SD",
    "retrocrush": "RetroCrush.us@SD",
    "asiancrush": "AsianCrush.us@SD",
    "my cinema europe": "MyCinemaEurope.ch@SD",
    "true crime": "TrueCrime.uk",
    "unsolved mysteries": "UnsolvedMysteries.us@US",
    "outdoor channel": "OutdoorChannel.us@HD",
    "outdoor channel hd": "OutdoorChannel.us@HD",
    "cgtn documentary": "CGTNDocumentary.cn@SD",
    "nhl network": "NHLNetwork.us@SD",
    "nba tv": "NBATV.us@SD",
    "pga tour": "PGATour.us@SD",
    "motorvision": "Motorvision.de@SD",
    "motorvision tv": "Motorvision.de@SD",
    "stadium": "Stadium.us@SD",
    "sportsgrid": "SportsGrid.us@SD",
    "outdoor america": "OutdoorAmerica.us@SD",
    "failarmy": "FailArmy.us@UK",
    "dry bar comedy": "DryBarComedy.us",
    "drybar comedy": "DryBarComedy.us",
    "deal or no deal": "DealorNoDeal.us@SD",
    "fear factor": "FearFactor.us@US",
    "just for laughs gags": "JustforLaughsGags.us@SD",
    "snl vault": "SNLVault.us@SD",
    "now 70s": "Now70s.uk",
    "now 80s": "Now80s.uk",
    "now rock": "NowRock.uk",
    "stingray classica": "StingrayClassica.ca@SD",
    "movie music by stingray": "MovieMusicbyStingray.ca@HD",
    "pbs kids": "PBSKids.us@SD",
    "kartoon channel": "KartoonChannel.us@SD",
    "kartoon channel!": "KartoonChannel.us@SD",
    "baby shark tv": "BabySharkTV.us@SD",
    "super simple songs": "SuperSimpleSongs.us@SD",
    "toongoggles": "ToonGoggles.us@SD",
    "teletubbies": "Teletubbies.uk@SD",
    "хорошее кино": "HorosheeKino.ru@SD",
    "horoshee kino": "HorosheeKino.ru@SD",
    "нтв сериал": "NTVSeries.ru@SD",
    "ntv serial": "NTVSeries.ru@SD",
    "нтв стиль": "NTVStyle.ru@SD",
    "ntv style": "NTVStyle.ru@SD",
    "нтв": "NTV.ru@SD",
    "ntv": "NTV.ru@SD",
    "a2": "A2.ru@SD",
    "министерство идей": "Ministerstvoidey.ru@SD",
    "home 4k": "Home4K.ru@SD",
    "кулинар тв": "KulinarTV.ru@SD",
    "карусель": "Carousel.ru@SD",
    "carousel": "Carousel.ru@SD",
    "baby time": "BabyTime.ru@SD",
    "bridge": "BRIDGE.ru@SD",
    "bridge tv": "BRIDGE.ru@SD",
    "bridge rock": "BRIDGERock.ru@SD",
    "hit fm": "HitFM.md@SD",
    "матч премьер": "MatchPremier.ru@SD",
    "матч! премьер": "MatchPremier.ru@SD",
    "москва доверие": "MoskvaDoveriye.ru@SD",
    "москва. доверие": "MoskvaDoveriye.ru@SD",
    # Expanded International FTA/FAST Aliases
    "dateline 24/7": "Dateline247.us@SD",
    "dateline": "Dateline247.us@SD",
    "crime 360": "Crime360.us@SD",
    "danger tv": "DangerTV.us@SD",
    "dronetv": "DroneTV.us@SD",
    "unidentified": "Unidentified.us@SD",
    "wonder": "Wonder.uk@SD",
    "deadly women": "DeadlyWomen.us@UK",
    "cna originals": "CNAOriginals.sg@SD",
    "wedotv big stories": "wedotvBigStories.ch@INT",
    "intravel": "INTRAVEL.nl@Philippines",
    "space live powered by sen": "SpaceLivepoweredbysen.uk@SD",
    "inside crime": "InsideCrime.us@UK",
    "law & crime": "LawCrime.us@SD",
    "law and crime": "LawCrime.us@SD",
    "the walking dead universe": "TheWalkingDeadUniverse.us@SD",
    "walking dead universe": "TheWalkingDeadUniverse.us@SD",
    "stories by amc": "StoriesbyAMC.us@SD",
    "britbox mysteries": "BritBoxMysteries.us@SD",
    "midsomer murders": "MidsomerMurders.us@SD",
    "charge!": "Charge.us@SD",
    "charge": "Charge.us@SD",
    "haunttv": "HauntTV.ca@SD",
    "haunt tv": "HauntTV.ca@SD",
    "maverick black cinema": "MaverickBlackCinema.us@SD",
    "allblk gems": "ALLBLKGems.us@SD",
    "new k.movies": "NEWKMOVIES.us@SD",
    "portlandia": "Portlandia.us@SD",
    "cbs news": "CBSNews.us@SD",
    "cbs news 24/7": "CBSNews.us@SD",
    "nbc news now": "NBCNewsNOW.us@SD",
    "reuters": "ReutersTV.us@SD",
    "reuters tv": "ReutersTV.us@SD",
    "cna": "CNA.sg@SD",
    "channel newsasia": "CNA.sg@SD",
    "cnn originals": "CNNOriginals.us@SD",
    "today all day": "TODAYAllDay.us@SD",
    "cheddar news": "CheddarNews.us@SD",
    "cheddar": "CheddarNews.us@SD",
    "voa tv": "VoATV.us@SD",
    "voice of america": "VoATV.us@SD",
    "news12 new york": "News12NewYork.us@SD",
    "news 12 new york": "News12NewYork.us@SD",
    "weathernation": "WeatherNation.us",
    "the first tv": "TheFirstTV.us@SD",
    "salem news channel": "SalemNewsChannel.us@SD",
    "flohockey": "FloHockey.us@HD",
    "floracing": "FloRacing.us@HD",
    "world poker tour": "WorldPokerTour.us@US",
    "wpt": "WorldPokerTour.us@US",
    "tsn the ocho": "TSNTheOcho.ca@SD",
    "draftkings network": "DraftKingsNetwork.us@SD",
    "fite 24/7": "FITE247.us@SD",
    "acc digital network": "ACCDigitalNetwork.us@SD",
    "pac-12 insider": "Pac12Insider.us@SD",
    "powernation tv": "PowerNationTV.us@SD",
    "powernation": "PowerNationTV.us@SD",
    "racer select": "RacerSelect.us@SD",
    "strongman champions league": "StrongmanChampionsLeague.uk@SD",
    "unbeaten": "Unbeaten.us@SD",
    "cricket gold": "CricketGold.au@SD",
    "horse & country tv": "HorseCountryTV.uk@SD",
    "horse and country": "HorseCountryTV.uk@SD",
    "pursuitup": "PursuitUP.us@SD",
    "waypoint tv": "WaypointTV.us@SD",
    "the cowboy channel canada": "TheCowboyChannelCanada.ca@SD",
    "the graham norton show": "TheGrahamNortonShow.uk@SD",
    "graham norton": "TheGrahamNortonShow.uk@SD",
    "nbc comedy vault": "NBCComedyVault.us@SD",
    "tastemade": "Tastemade.us@US",
    "bon appetit": "bonappetit.us@SD",
    "bon appétit": "bonappetit.us@SD",
    "wipeout xtra": "WipeoutXtra.us@SD",
    "rifftrax": "RiffTrax.us@US",
    "this old house": "ThisOldHouse.us@SD",
    "tiny house nation": "TinyHouseNation.us@SD",
    "homes under hammer": "HomesUnderHammer.us@UK",
    "homes under the hammer": "HomesUnderHammer.us@UK",
    "home.made.nation": "HomeMadeNation.us@SD",
    "the design network": "TheDesignNetwork.us@SD",
    "johnny carson tv": "JohnnyCarsonTV.us@SD",
    "the carol burnett show": "TheCarolBurnettShow.us@SD",
    "pbs antiques roadshow": "PBSAntiquesRoadshow.us@SD",
    "impossible quiz show": "ImpossibleQuizShow.us@SD",
    "made in hollywood": "MadeInHollywood.us@SD",
    "the nest": "TheNest.us@SD",
    "reelz famous & infamous": "ReelzFamousInfamous.us@HD",
    "dog the bounty hunter": "DogtheBountyHunter.us@UK",
    "k-content by cj enm": "KContentbyCJENM.us@SD",
    "all reality by we tv": "AllRealitybyWEtv.us@SD",
    "all weddings we tv": "AllWeddingsWEtv.us@SD",
    "vevo pop": "VevoPop.us@SD",
    "california music channel": "CaliforniaMusicChannel.us@SD",
    "stingray hit list": "StingrayHitList.ca@SD",
    "stingray everything '80s": "StingrayEverything80s.ca@SD",
    "stingray everything 80s": "StingrayEverything80s.ca@SD",
    "stingray nothin' but 90s": "StingrayNothinBut90s.ca@SD",
    "stingray nothin but 90s": "StingrayNothinBut90s.ca@SD",
    "stingray flashback 70's": "StingrayFlashback70s.ca@SD",
    "stingray flashback 70s": "StingrayFlashback70s.ca@SD",
    "stingray smooth jazz": "StingraySmoothJazz.ca@SD",
    "stingray soul storm": "StingraySoulStorm.ca@SD",
    "stingray hot country": "StingrayHotCountry.ca@SD",
    "stingray today's k-pop": "StingrayTodaysKPop.ca@SD",
    "stingray today's latin pop": "StingrayTodaysLatinPop.ca@SD",
    "stingray naturescape": "StingrayNaturescape.ca@SD",
    "stingray the spa": "StingrayTheSpa.ca@SD",
    "stingray karaoke": "StingrayKaraoke.ca@SD",
    "happykids": "HappyKids.us@SD",
    "happy kids": "HappyKids.us@SD",
    "ryan and friends": "RyanandFriends.us@SD",
    "ninja kidz tv": "NinjaKidzTV.us@SD",
    "tg junior": "TGJunior.us@SD",
    "brat tv": "BratTV.us@SD",
    "skwad play": "SkwadPlay.us@SD",
    "camp spoopy": "CampSpoopy.us@SD",
    "cartoon cartoons": "CartoonCartoons.us@SD",
}

TARGET_GZIP_BYTES = 1050 * 1024          # Target lean size (~1 MB) for 275+ channels over 48-60h window
HARD_MAX_GZIP_BYTES = 1800 * 1024        # Hard upper cap (< 1.8 MB)
MAX_FEED_DOWNLOAD_BYTES = 28 * 1024 * 1024
MAX_DESC_CHARS = 240
MAX_CAT_CHARS = 48
USER_AGENT = "CurlyPlay-EPG/4.2 (+https://github.com/gmepar/CurlyPlay)"
TIME_RE = re.compile(
    r"^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})(?:\s*(?:([+-])(\d{2}):?(\d{2})|([Zz])))?"
)
WS_RE = re.compile(r"\s+")
PREFIX_CC_RE = re.compile(r"^[a-z]{2}\s*[-:|]\s*")
SUFFIX_CC_RE = re.compile(r"\.(?:ge|ru|uk|gb|us|de|fr|nl|ca|es|ch|za|in|sa|ua|at|sk)$")
QUALITY_TAIL_RE = re.compile(r"(?:\s+(?:hd|fhd|uhd|4k|sd|\+0|msk|russia|english|en|uk|us|eu|int|tv))+$")
PUNCT_RE = re.compile(r"[^\w\s]", re.UNICODE)


def normalize_name(text: str) -> str:
    s = WS_RE.sub(" ", text.strip().lower())
    s = PREFIX_CC_RE.sub("", s)
    s = SUFFIX_CC_RE.sub("", s)
    return s.strip()


def normalize_loose(text: str) -> str:
    s = normalize_name(text)
    s = re.sub(r"\([^)]*\)|\[[^\]]*\]", " ", s)
    s = PUNCT_RE.sub(" ", s)
    s = WS_RE.sub(" ", s).strip()
    s = QUALITY_TAIL_RE.sub("", s).strip()
    return s


def trim_text(text: str, max_chars: int) -> str:
    if not text or max_chars <= 0:
        return ""
    clean = WS_RE.sub(" ", text.strip())
    if len(clean) <= max_chars:
        return clean
    return clean[: max(1, max_chars - 1)].rstrip() + "…"


def parse_xmltv_time(raw: str | None) -> datetime | None:
    if not raw:
        return None
    m = TIME_RE.match(raw.strip())
    if not m:
        return None
    try:
        year, month, day, hour, minute, second = (int(m.group(i)) for i in range(1, 7))
        if m.group(7):
            sign = -1 if m.group(7) == "-" else 1
            tz_h = int(m.group(8))
            tz_m = int(m.group(9))
            tz = timezone(timedelta(minutes=sign * (tz_h * 60 + tz_m)))
        else:
            tz = timezone.utc
        dt = datetime(year, month, day, hour, minute, second, tzinfo=tz)
        return dt.astimezone(timezone.utc)
    except ValueError:
        return None


def format_xmltv_utc(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).strftime("%Y%m%d%H%M%S +0000")


def load_targets(channels_path: str):
    with open(channels_path, "r", encoding="utf-8") as f:
        data = json.load(f)
    channels = data if isinstance(data, list) else data.get("channels", [])

    canonical_names: dict[str, str] = {}
    exact_map: dict[str, str] = {}
    base_map: dict[str, str] = {}
    name_map: dict[str, str] = {}
    loose_map: dict[str, str] = {}

    for ch in channels:
        epg_id = (ch.get("epgId") or "").strip()
        name = (ch.get("name") or "").strip()
        if not epg_id:
            continue
        if epg_id not in canonical_names:
            canonical_names[epg_id] = name or epg_id

        low = epg_id.lower()
        exact_map[low] = epg_id

        base = low.split("@", 1)[0]
        if base and base not in base_map:
            base_map[base] = epg_id

        if name:
            norm = normalize_name(name)
            if len(norm) >= 2 and norm not in name_map:
                name_map[norm] = epg_id
            loose = normalize_loose(name)
            if len(loose) >= 4 and loose not in loose_map:
                loose_map[loose] = epg_id

    for alias_key, target_id in CURATED_ALIASES.items():
        if target_id in canonical_names:
            nk = normalize_name(alias_key)
            if nk:
                name_map[nk] = target_id
            lk = normalize_loose(alias_key)
            if len(lk) >= 3 and lk not in loose_map:
                loose_map[lk] = target_id

    return canonical_names, exact_map, base_map, name_map, loose_map


def is_blocked_collision(target: str, src_low: str, norm_dn: str) -> bool:
    if target == "1TV.ge":
        if src_low.endswith(".ru") or "russia" in src_low or "первый" in norm_dn or (
            norm_dn == "first channel" and not src_low.endswith(".ge")
        ):
            return True
    if target == "DW.de" and ("arabic" in norm_dn or "español" in norm_dn or "espanol" in norm_dn):
        return True
    if target == "France24.fr" and any(k in norm_dn for k in ("français", "francais", "arabic", "español", "espanol", "ar", "es")):
        if "english" not in norm_dn and " en" not in norm_dn:
            return True
    if target == "EuronewsEnglish.fr" and any(k in norm_dn for k in ("рус", "ru", "fr", "de", "it", "es", "georgia", "საქართველო")):
        if "english" not in norm_dn and " en" not in norm_dn:
            return True
    return False


def match_source_channel_id(
    src_id: str,
    display_names: list[str],
    exact_map: dict[str, str],
    base_map: dict[str, str],
    name_map: dict[str, str],
    loose_map: dict[str, str],
) -> str | None:
    low = src_id.strip().lower()
    if not low:
        return None

    if low in exact_map:
        return exact_map[low]

    base = low.split("@", 1)[0]
    if base in base_map:
        return base_map[base]

    for dn in display_names:
        norm = normalize_name(dn)
        if not norm:
            continue
        if norm in name_map:
            target = name_map[norm]
            if not is_blocked_collision(target, low, norm):
                return target

    norm_id = normalize_name(low.replace("_", " ").replace("-", " "))
    if norm_id in name_map:
        target = name_map[norm_id]
        if not is_blocked_collision(target, low, norm_id):
            return target

    for dn in display_names:
        loose = normalize_loose(dn)
        if len(loose) >= 4 and loose in loose_map:
            target = loose_map[loose]
            if not is_blocked_collision(target, low, normalize_name(dn)):
                return target

    return None


# Programme tuple: (start_dt, stop_dt, title, desc, category)
ProgEntry = tuple[datetime, datetime, str, str, str]


def fetch_and_parse_feed(
    url: str,
    ssl_ctx: ssl.SSLContext,
    exact_map: dict[str, str],
    base_map: dict[str, str],
    name_map: dict[str, str],
    loose_map: dict[str, str],
    window_start: datetime,
    window_end: datetime,
    timeout: int = 15,
    max_seconds: float = 30.0,
) -> tuple[str, bool, float, int, dict[str, list[ProgEntry]], str]:
    t0 = time.monotonic()
    deadline = t0 + max_seconds
    try:
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": USER_AGENT,
                "Accept-Encoding": "identity",
            },
        )
        with urllib.request.urlopen(req, timeout=timeout, context=ssl_ctx) as resp:
            chunks = []
            total = 0
            while True:
                if time.monotonic() > deadline:
                    raise TimeoutError(f"Download exceeded {max_seconds:.0f}s budget")
                chunk = resp.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > MAX_FEED_DOWNLOAD_BYTES:
                    raise ValueError(f"Feed exceeds {MAX_FEED_DOWNLOAD_BYTES // (1024 * 1024)} MB cap")
                chunks.append(chunk)
            raw_bytes = b"".join(chunks)

        if not raw_bytes:
            return url, True, time.monotonic() - t0, 0, {}, ""

        if raw_bytes[:2] == b"\x1f\x8b":
            xml_stream: io.BufferedIOBase = gzip.GzipFile(fileobj=io.BytesIO(raw_bytes))
        else:
            xml_stream = io.BytesIO(raw_bytes)

        src_to_canonical: dict[str, str] = {}
        feed_programs: dict[str, list[ProgEntry]] = {}
        root_elem = None
        processed = 0

        try:
            for event, elem in ET.iterparse(xml_stream, events=("start", "end")):
                if event == "start":
                    if root_elem is None:
                        root_elem = elem
                    continue

                tag = elem.tag
                if "}" in tag:
                    tag = tag.rsplit("}", 1)[-1]

                if tag == "channel":
                    src_id = (elem.attrib.get("id") or "").strip()
                    if src_id:
                        dns = [
                            (dn.text or "").strip()
                            for dn in elem.findall("display-name")
                            if dn.text and dn.text.strip()
                        ]
                        matched = match_source_channel_id(src_id, dns, exact_map, base_map, name_map, loose_map)
                        if matched:
                            src_to_canonical[src_id] = matched
                    elem.clear()
                    if root_elem is not None:
                        root_elem.clear()

                elif tag == "programme":
                    processed += 1
                    if processed % 2000 == 0 and time.monotonic() > deadline:
                        break
                    src_ch = (elem.attrib.get("channel") or "").strip()
                    canonical = src_to_canonical.get(src_ch)
                    if canonical is None and src_ch:
                        matched = match_source_channel_id(src_ch, [], exact_map, base_map, name_map, loose_map)
                        if matched:
                            canonical = matched
                            src_to_canonical[src_ch] = matched

                    if canonical is not None:
                        start_dt = parse_xmltv_time(elem.attrib.get("start"))
                        stop_dt = parse_xmltv_time(elem.attrib.get("stop"))
                        if (
                            start_dt is not None
                            and stop_dt is not None
                            and stop_dt > start_dt
                            and stop_dt > window_start
                            and start_dt < window_end
                        ):
                            title_el = elem.find("title")
                            title = WS_RE.sub(" ", (title_el.text or "").strip()) if title_el is not None else ""
                            if title:
                                desc_el = elem.find("desc")
                                desc = trim_text(desc_el.text or "", MAX_DESC_CHARS) if desc_el is not None else ""
                                cat_el = elem.find("category")
                                cat = trim_text(cat_el.text or "", MAX_CAT_CHARS) if cat_el is not None else ""
                                feed_programs.setdefault(canonical, []).append((start_dt, stop_dt, title, desc, cat))
                    elem.clear()
                    if root_elem is not None:
                        root_elem.clear()
        finally:
            xml_stream.close()

        return url, True, time.monotonic() - t0, len(raw_bytes), feed_programs, ""
    except Exception as exc:
        return url, False, time.monotonic() - t0, 0, {}, f"{type(exc).__name__}: {exc}"


def render_xmltv_bytes(
    canonical_names: dict[str, str],
    collected: dict[str, list[ProgEntry]],
    horizon_end: datetime,
    desc_cap: int = MAX_DESC_CHARS,
) -> tuple[bytes, int, int, int]:
    parts: list[str] = [
        '<?xml version="1.0" encoding="UTF-8"?>\n',
        '<tv generator-info-name="CurlyPlay-EPG">\n',
    ]

    matched_channels = [cid for cid in canonical_names if cid in collected and collected[cid]]
    prog_count = 0
    desc_count = 0

    for cid in matched_channels:
        cname = canonical_names[cid]
        parts.append(
            f'<channel id="{escape(cid)}"><display-name>{escape(cname)}</display-name></channel>\n'
        )

    for cid in matched_channels:
        seen: set[tuple[datetime, datetime]] = set()
        items = sorted(collected[cid], key=lambda x: (x[0], x[1]))
        esc_cid = escape(cid)
        for start_dt, stop_dt, title, desc, cat in items:
            if start_dt >= horizon_end:
                continue
            key = (start_dt, stop_dt)
            if key in seen:
                continue
            seen.add(key)
            inner = [f"<title>{escape(title)}</title>"]
            if desc and desc_cap > 0:
                short_desc = trim_text(desc, desc_cap)
                if short_desc:
                    inner.append(f"<desc>{escape(short_desc)}</desc>")
                    desc_count += 1
            if cat:
                inner.append(f"<category>{escape(cat)}</category>")
            parts.append(
                f'<programme start="{format_xmltv_utc(start_dt)}" '
                f'stop="{format_xmltv_utc(stop_dt)}" '
                f'channel="{esc_cid}">{"".join(inner)}</programme>\n'
            )
            prog_count += 1

    parts.append("</tv>\n")
    xml_bytes = "".join(parts).encode("utf-8")

    gz_buf = io.BytesIO()
    with gzip.GzipFile(filename="epg.xml", mode="wb", fileobj=gz_buf, compresslevel=9, mtime=0) as gz:
        gz.write(xml_bytes)
    return gz_buf.getvalue(), len(matched_channels), prog_count, desc_count


def count_descriptions(progs: list[ProgEntry]) -> int:
    return sum(1 for p in progs if p[3])


def count_future_programs(collected: dict[str, list[ProgEntry]], now_utc: datetime) -> int:
    return sum(1 for progs in collected.values() for p in progs if p[1] > now_utc)


def load_existing_future_programs(
    existing_path: str,
    canonical_names: dict[str, str],
    now_utc: datetime,
    window_end: datetime,
) -> dict[str, list[ProgEntry]]:
    """Retains valid future programmes (stop > now) from the existing epg.xml.gz so
    transient upstream feed outages never wipe out valid schedules."""
    if not existing_path or not os.path.isfile(existing_path):
        return {}
    retained: dict[str, list[ProgEntry]] = {}
    try:
        with open(existing_path, "rb") as fh:
            raw = fh.read()
        if not raw:
            return {}
        xml_stream: io.BufferedIOBase = (
            gzip.GzipFile(fileobj=io.BytesIO(raw)) if raw[:2] == b"\x1f\x8b" else io.BytesIO(raw)
        )
        root_elem = None
        try:
            for event, elem in ET.iterparse(xml_stream, events=("start", "end")):
                if event == "start":
                    if root_elem is None:
                        root_elem = elem
                    continue
                tag = elem.tag.rsplit("}", 1)[-1] if "}" in elem.tag else elem.tag
                if tag == "programme":
                    cid = (elem.attrib.get("channel") or "").strip()
                    if cid in canonical_names:
                        start_dt = parse_xmltv_time(elem.attrib.get("start"))
                        stop_dt = parse_xmltv_time(elem.attrib.get("stop"))
                        if (
                            start_dt is not None
                            and stop_dt is not None
                            and stop_dt > start_dt
                            and stop_dt > now_utc
                            and start_dt < window_end
                        ):
                            title_el = elem.find("title")
                            title = WS_RE.sub(" ", (title_el.text or "").strip()) if title_el is not None else ""
                            if title:
                                desc_el = elem.find("desc")
                                desc = trim_text(desc_el.text or "", MAX_DESC_CHARS) if desc_el is not None else ""
                                cat_el = elem.find("category")
                                cat = trim_text(cat_el.text or "", MAX_CAT_CHARS) if cat_el is not None else ""
                                retained.setdefault(cid, []).append((start_dt, stop_dt, title, desc, cat))
                    elem.clear()
                    if root_elem is not None:
                        root_elem.clear()
        finally:
            xml_stream.close()
    except Exception:
        return {}
    return retained


def main() -> int:
    parser = argparse.ArgumentParser(description="Build lightweight personal XMLTV epg.xml.gz for CurlyPlay.")
    parser.add_argument("--channels", default="channels.json", help="Path to channels.json")
    parser.add_argument("--output", default="epg.xml.gz", help="Output gzipped XMLTV file")
    parser.add_argument(
        "--mirror-output",
        default="",
        help="Optional secondary gzipped XMLTV mirror path (e.g., docs/epg.xml.gz)",
    )
    parser.add_argument("--hours-back", type=int, default=12, help="Past window hours (default: 12)")
    parser.add_argument("--hours-ahead", type=int, default=60, help="Future window hours (default: 60)")
    parser.add_argument(
        "--min-future-programs",
        type=int,
        default=500,
        help="Safety floor of active/future programmes required to overwrite existing output",
    )
    parser.add_argument("--timeout", type=int, default=20, help="Per-feed HTTP socket timeout in seconds")
    parser.add_argument("--max-seconds", type=float, default=75.0, help="Per-feed wall-clock budget in seconds")
    parser.add_argument("--workers", type=int, default=6, help="Parallel fetch/parse workers")
    args = parser.parse_args()

    canonical_names, exact_map, base_map, name_map, loose_map = load_targets(args.channels)
    if not canonical_names:
        print("No channels with epgId found in channels.json.", file=sys.stderr, flush=True)
        return 1

    now_utc = datetime.now(timezone.utc)
    window_start = now_utc - timedelta(hours=args.hours_back)
    window_end = now_utc + timedelta(hours=args.hours_ahead)
    ssl_ctx = ssl.create_default_context()

    existing_future = load_existing_future_programs(args.output, canonical_names, now_utc, window_end)
    existing_future_count = count_future_programs(existing_future, now_utc)

    print(
        f"Building personal EPG for {len(canonical_names)} channels across {len(DEFAULT_FEEDS)} feeds "
        f"(window: -{args.hours_back}h .. +{args.hours_ahead}h UTC, existing retained future: {existing_future_count})...",
        flush=True,
    )

    def run_one(feed_url: str):
        return fetch_and_parse_feed(
            url=feed_url,
            ssl_ctx=ssl_ctx,
            exact_map=exact_map,
            base_map=base_map,
            name_map=name_map,
            loose_map=loose_map,
            window_start=window_start,
            window_end=window_end,
            timeout=args.timeout,
            max_seconds=args.max_seconds,
        )

    results_by_idx: dict[int, tuple] = {}
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        future_to_idx = {pool.submit(run_one, u): idx for idx, u in enumerate(DEFAULT_FEEDS)}
        for fut in as_completed(future_to_idx):
            idx = future_to_idx[fut]
            res = fut.result()
            results_by_idx[idx] = res
            url, ok, elapsed, raw_size, feed_progs, err_msg = res
            if ok:
                mb = raw_size / (1024 * 1024)
                p_total = sum(len(v) for v in feed_progs.values())
                print(
                    f"  [DONE] {elapsed:5.1f}s ({mb:4.1f} MB)  found {len(feed_progs):3d} ch / {p_total:5d} progs  <- {url}",
                    flush=True,
                )
            else:
                print(f"  [SKIP] {elapsed:5.1f}s  {err_msg}  <- {url}", flush=True)

    collected: dict[str, list[ProgEntry]] = {}
    feeds_ok = 0

    for idx in range(len(DEFAULT_FEEDS)):
        url, ok, _, _, feed_progs, _ = results_by_idx[idx]
        if not ok:
            continue
        feeds_ok += 1
        for cid, progs in feed_progs.items():
            if not progs:
                continue
            if cid not in collected:
                collected[cid] = progs
            elif count_descriptions(collected[cid]) == 0 and count_descriptions(progs) > 0:
                # Upgrade channel feed when a secondary feed provides rich descriptions
                collected[cid] = progs

    # Resilient merge: if an upstream feed temporarily failed for any channel, preserve valid
    # future programmes (stop > now) from the existing epg.xml.gz instead of wiping them out.
    retained_channels = 0
    for cid, old_progs in existing_future.items():
        if not old_progs:
            continue
        fresh_progs = collected.get(cid)
        has_fresh_future = bool(fresh_progs and any(p[1] > now_utc for p in fresh_progs))
        if not has_fresh_future:
            collected[cid] = old_progs
            retained_channels += 1

    if retained_channels > 0:
        print(
            f"  [MERGE] Retained valid future schedules for {retained_channels} channel(s) from previous epg.xml.gz.",
            flush=True,
        )

    merged_future_count = count_future_programs(collected, now_utc)
    if merged_future_count < args.min_future_programs:
        print(
            f"ERROR: Merged active/future programmes ({merged_future_count}) fell below safety floor "
            f"({args.min_future_programs}); aborting without overwriting {args.output}.",
            file=sys.stderr,
            flush=True,
        )
        return 1

    if existing_future_count >= args.min_future_programs and merged_future_count < int(existing_future_count * 0.35):
        print(
            f"ERROR: Merged active/future programmes ({merged_future_count}) dropped sharply vs existing "
            f"({existing_future_count}); aborting without overwriting {args.output}.",
            file=sys.stderr,
            flush=True,
        )
        return 1

    gz_bytes = b""
    ch_cnt = 0
    prog_cnt = 0
    desc_cnt = 0
    # Step 1: Preserve generous 48-60h forward horizon while keeping gzip output compact (< 780 KB)
    trim_plan = [
        (args.hours_ahead, MAX_DESC_CHARS),
        (48, MAX_DESC_CHARS),
        (48, 180),
        (36, 160),
        (24, 140),
    ]
    for ahead_h, d_cap in trim_plan:
        horizon = now_utc + timedelta(hours=min(args.hours_ahead, ahead_h))
        gz_bytes, ch_cnt, prog_cnt, desc_cnt = render_xmltv_bytes(
            canonical_names, collected, horizon, desc_cap=d_cap
        )
        if len(gz_bytes) <= TARGET_GZIP_BYTES:
            if ahead_h < args.hours_ahead or d_cap < MAX_DESC_CHARS:
                print(
                    f"  [TRIM] Adjusted window to +{ahead_h}h (desc <= {d_cap} chars) "
                    f"for compact {len(gz_bytes) / 1024.0:.1f} KB output.",
                    flush=True,
                )
            break
    if len(gz_bytes) > HARD_MAX_GZIP_BYTES:
        horizon = now_utc + timedelta(hours=24)
        gz_bytes, ch_cnt, prog_cnt, desc_cnt = render_xmltv_bytes(
            canonical_names, collected, horizon, desc_cap=90
        )

    tmp_path = f"{args.output}.tmp"
    with open(tmp_path, "wb") as out_f:
        out_f.write(gz_bytes)
    os.replace(tmp_path, args.output)

    if args.mirror_output:
        mirror_dir = os.path.dirname(args.mirror_output)
        if mirror_dir:
            os.makedirs(mirror_dir, exist_ok=True)
        mirror_tmp = f"{args.mirror_output}.tmp"
        with open(mirror_tmp, "wb") as mf:
            mf.write(gz_bytes)
        os.replace(mirror_tmp, args.mirror_output)

    size_kb = len(gz_bytes) / 1024.0
    print(
        f"Done: {ch_cnt}/{len(canonical_names)} channels matched, "
        f"{prog_cnt} programmes ({merged_future_count} active/future, {desc_cnt} with <desc>), "
        f"{feeds_ok}/{len(DEFAULT_FEEDS)} feeds OK, "
        f"output={args.output} ({size_kb:.1f} KB gzipped)"
        + (f", mirror={args.mirror_output}" if args.mirror_output else "")
        + ".",
        flush=True,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
