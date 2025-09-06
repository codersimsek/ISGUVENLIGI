from flask import Flask, request, jsonify
from datetime import datetime

app = Flask(__name__)
son_veri = {}

@app.route('/heartrate', methods=['POST'])
def veri_al():
    global son_veri
    veri = request.json
    timestamp = int(veri.get("timestamp", datetime.now().timestamp() * 1000))
    user_id = veri.get("user_id", "bilinmeyen")

    if user_id not in son_veri:
        son_veri[user_id] = {}

    # FALL DETECTED mesajı varsa:
    if veri.get("event") == "fall_detected":
        print(f"‼️ DÜŞME UYARISI ALINDI – Zaman: {datetime.fromtimestamp(timestamp / 1000)}")
        return "OK", 200
    
    
    # Kalp atışı varsa
    if 'heart_rate' in veri:
        son_veri['heartRate'] = veri['heart_rate']
        print(f"❤️ Nabız: {veri['heart_rate']} - Zaman: {datetime.fromtimestamp(timestamp / 1000)}")




    return "OK", 200

@app.route('/latest/<user_id>', methods=['GET'])
def kullanici_verisi(user_id):
    if user_id in son_veri:
        return jsonify(son_veri[user_id])
    return jsonify({}), 404

if __name__ == '__main__':
    app.run(host='0.0.0.0', port=5000)
