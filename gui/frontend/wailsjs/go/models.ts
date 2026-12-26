export namespace main {
	
	export class Config {
	    server: string;
	    name: string;
	    lastVideo: string;
	    voiceGainPct?: number;
	    ducking?: boolean;
	    micDeviceId?: string;
	    speakerDeviceId?: string;
	    alwaysOnTop?: boolean;
	    closeToTray?: boolean;
	
	    static createFrom(source: any = {}) {
	        return new Config(source);
	    }
	
	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.server = source["server"];
	        this.name = source["name"];
	        this.lastVideo = source["lastVideo"];
	        this.voiceGainPct = source["voiceGainPct"];
	        this.ducking = source["ducking"];
	        this.micDeviceId = source["micDeviceId"];
	        this.speakerDeviceId = source["speakerDeviceId"];
	        this.alwaysOnTop = source["alwaysOnTop"];
	        this.closeToTray = source["closeToTray"];
	    }
	}
	export class MemberInfo {
	    name: string;
	    state: string;
	    file?: string;
	    duration?: number;
	    size?: number;
	    fileHash?: string;
	    fileMatch?: string;
	    isHost?: boolean;
	    online: boolean;
	    videoEpoch?: number;

	    static createFrom(source: any = {}) {
	        return new MemberInfo(source);
	    }

	    constructor(source: any = {}) {
	        if ('string' === typeof source) source = JSON.parse(source);
	        this.name = source["name"];
	        this.state = source["state"];
	        this.file = source["file"];
	        this.duration = source["duration"];
	        this.size = source["size"];
	        this.fileHash = source["fileHash"];
	        this.fileMatch = source["fileMatch"];
	        this.isHost = source["isHost"];
	        this.online = source["online"];
	        this.videoEpoch = source["videoEpoch"];
	    }
	}

}

